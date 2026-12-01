package ai.finvo.dot.mobile.system

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import ai.finvo.dot.mobile.core.DotAndroidHandoffUrlBuilder
import ai.finvo.dot.mobile.core.DotAndroidShortcutCatalog
import ai.finvo.dot.mobile.core.DotComboActionPlan
import ai.finvo.dot.mobile.core.DotDeviceModuleDescriptor
import ai.finvo.dot.mobile.core.DotDeviceToolRequest
import ai.finvo.dot.mobile.core.DotDeviceToolResultPayload
import ai.finvo.dot.mobile.core.DotLocalStorage
import ai.finvo.dot.mobile.core.DotUIWidget
import ai.finvo.dot.mobile.core.DotVaultHttpClient
import ai.finvo.dot.mobile.core.DotVaultSecurityGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

class DeviceConnectorHub(
    private val context: Context,
    private val calendarManager: AndroidCalendarSyncManager,
    private val storage: DotLocalStorage? = null,
    private val vaultHttpClient: DotVaultHttpClient = DotVaultHttpClient()
) {
    private val prefs = context.getSharedPreferences("dot_device_connectors", Context.MODE_PRIVATE)

    var alarmsEnabled: Boolean
        get() = prefs.getBoolean("alarms_enabled", true)
        set(value) { prefs.edit().putBoolean("alarms_enabled", value).apply() }

    var mapsEnabled: Boolean
        get() = prefs.getBoolean("maps_enabled", true)
        set(value) { prefs.edit().putBoolean("maps_enabled", value).apply() }

    var musicEnabled: Boolean
        get() = prefs.getBoolean("music_enabled", true)
        set(value) { prefs.edit().putBoolean("music_enabled", value).apply() }

    var shortcutsEnabled: Boolean
        get() = prefs.getBoolean("shortcuts_enabled", true)
        set(value) { prefs.edit().putBoolean("shortcuts_enabled", value).apply() }

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun buildCapabilityDescriptors(): List<DotDeviceModuleDescriptor> = listOf(
        DotDeviceModuleDescriptor(
            id = "alarms",
            title = "系统闹钟与倒计时",
            enabled = alarmsEnabled,
            available = true,
            tools = listOf("alarms.create", "alarms.timer"),
            statusText = if (alarmsEnabled) "可用" else "已暂停"
        ),
        DotDeviceModuleDescriptor(
            id = "location_maps",
            title = "位置与多图导航",
            enabled = mapsEnabled,
            available = true,
            tools = listOf("maps.search", "maps.handoff"),
            statusText = if (mapsEnabled) "高德/百度/系统地图接力" else "已暂停"
        ),
        DotDeviceModuleDescriptor(
            id = "calendar",
            title = "系统日历",
            enabled = calendarManager.hasReadPermission(),
            available = true,
            tools = listOf("calendar.query", "calendar.create"),
            statusText = if (calendarManager.hasReadPermission()) "已授权" else "未授权"
        ),
        DotDeviceModuleDescriptor(
            id = "music",
            title = "音乐控播与接力",
            enabled = musicEnabled,
            available = true,
            tools = listOf("music.handoff", "music.play"),
            statusText = if (musicEnabled) "网易云 / QQ 音乐接力" else "已暂停"
        ),
        DotDeviceModuleDescriptor(
            id = "contacts",
            title = "通讯录快捷查找",
            enabled = hasContactsPermission(),
            available = true,
            tools = listOf("contacts.search"),
            statusText = if (hasContactsPermission()) "已授权" else "未授权"
        ),
        DotDeviceModuleDescriptor(
            id = "shortcuts",
            title = "快捷联动编排",
            enabled = shortcutsEnabled,
            available = true,
            tools = listOf("shortcuts.list", "shortcuts.recipes", "shortcuts.run", "combo.execute"),
            statusText = if (shortcutsEnabled) "已就绪 ${DotAndroidShortcutCatalog.prebuiltRecipes.size} 套配方" else "已暂停"
        ),
        DotDeviceModuleDescriptor(
            id = "clipboard",
            title = "本机剪贴板",
            enabled = true,
            available = true,
            tools = listOf("clipboard.read", "clipboard.write"),
            statusText = "剪贴板读写就绪"
        ),
        buildVaultCapabilityDescriptor()
    )

    private fun buildVaultCapabilityDescriptor(): DotDeviceModuleDescriptor {
        val vaultSummaries = storage?.loadVaultSecrets()?.filter { it.enabled }?.map { it.summary() }.orEmpty()
        val vaultTools = if (vaultSummaries.any { it.kind == "mcp" }) {
            listOf("vault.list", "vault.http", "vault.mcp")
        } else {
            listOf("vault.list", "vault.http")
        }
        val names = vaultSummaries.take(6).joinToString("、") { "${it.id}:${it.displayName}[${it.kind}]" }
        val statusText = if (vaultSummaries.isEmpty()) "未配置凭据" else "已就绪 ${vaultSummaries.size} 项（$names）"
        return DotDeviceModuleDescriptor(
            id = "vault",
            title = "个人服务凭据库（零暴露直连）",
            enabled = vaultSummaries.isNotEmpty(),
            available = true,
            tools = vaultTools,
            privacyMode = "keychain_on_device_only",
            statusText = statusText
        )
    }

    fun createAlarmFromConfirm(payload: Map<String, String>): String {
        val title = payload["title"] ?: "Dot 闹钟"
        val durSec = payload["durationSeconds"]?.toDoubleOrNull()?.toInt()
        if (durSec != null && durSec > 0) {
            launchTimerIntent(title = title, seconds = durSec)
            return "已唤起系统倒计时（$durSec 秒 · $title）"
        }
        val fireIso = payload["fireIso"]
        val zdt = parseZonedDateTime(fireIso) ?: ZonedDateTime.now().plusMinutes(10)
        launchAlarmIntent(title = title, hour = zdt.hour, minute = zdt.minute)
        val hhmm = zdt.format(DateTimeFormatter.ofPattern("HH:mm"))
        return "已设置系统闹钟 $hhmm（$title）"
    }

    suspend fun execute(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        return when (request.tool) {
            "alarms.create" -> executeCreateAlarm(request)
            "alarms.timer" -> executeCreateTimer(request)
            "maps.handoff", "maps.search" -> executeMapHandoff(request)
            "music.handoff", "music.play" -> executeMusicHandoff(request)
            "calendar.query" -> executeCalendarQuery(request)
            "calendar.create" -> executeCalendarCreate(request)
            "contacts.search" -> executeContactsSearch(request)
            "shortcuts.list" -> executeShortcutsList(request)
            "shortcuts.recipes" -> executeShortcutRecipes(request)
            "shortcuts.run" -> executeShortcutRun(request)
            "combo.execute" -> executeComboTool(request)
            "clipboard.read" -> executeClipboardRead(request)
            "clipboard.write" -> executeClipboardWrite(request)
            "vault.list" -> executeVaultList(request)
            "vault.http" -> executeVaultHttp(request)
            "vault.mcp" -> executeVaultMcp(request)
            else -> DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                error = "Android 暂不支持该设备工具：${request.tool}"
            )
        }
    }

    private fun argStr(args: JsonObject, key: String): String? =
        (args[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun argDouble(args: JsonObject, key: String): Double? =
        (args[key] as? JsonPrimitive)?.doubleOrNull

    private fun parseZonedDateTime(raw: String?): ZonedDateTime? {
        if (raw.isNullOrBlank()) return null
        return runCatching { Instant.parse(raw).atZone(ZoneId.systemDefault()) }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(raw).withZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
    }

    private fun launchAlarmIntent(title: String, hour: Int, minute: Int) {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_MESSAGE, title)
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun launchTimerIntent(title: String, seconds: Int) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_MESSAGE, title)
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun executeCreateAlarm(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val title = argStr(request.args, "title") ?: "Dot 闹钟"
        val zdt = parseZonedDateTime(argStr(request.args, "fireIso") ?: argStr(request.args, "time"))
            ?: return DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "请提供有效的闹钟时间")
        launchAlarmIntent(title = title, hour = zdt.hour, minute = zdt.minute)
        val timeLabel = zdt.format(DateTimeFormatter.ofPattern("HH:mm"))
        val widget = DotUIWidget(
            id = "wdg-alarm-${UUID.randomUUID().toString().take(8)}",
            kind = "alarm_card",
            title = title,
            subtitle = "系统闹钟 · 离线也会响",
            payload = mapOf("timeLabel" to timeLabel, "mode" to "alarm")
        )
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("ok", true)
                put("title", title)
                put("timeLabel", timeLabel)
                put("receipt", "已设置 $timeLabel 系统闹钟（$title）")
            },
            widget = widget
        )
    }

    private fun executeCreateTimer(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val title = argStr(request.args, "title") ?: "Dot 倒计时"
        val seconds = (request.args["durationSeconds"] as? JsonPrimitive)?.intOrNull
            ?: (request.args["seconds"] as? JsonPrimitive)?.intOrNull
            ?: 0
        if (seconds < 5) {
            return DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "倒计时至少需要 5 秒")
        }
        launchTimerIntent(title = title, seconds = seconds)
        val mins = seconds / 60
        val rem = seconds % 60
        val durLabel = if (mins > 0) (if (rem > 0) "${mins}分${rem}秒" else "${mins}分钟") else "${rem}秒"
        val widget = DotUIWidget(
            id = "wdg-alarm-${UUID.randomUUID().toString().take(8)}",
            kind = "alarm_card",
            title = title,
            subtitle = "系统倒计时 $durLabel",
            payload = mapOf("timeLabel" to durLabel, "mode" to "timer")
        )
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("ok", true)
                put("title", title)
                put("durationSeconds", seconds)
                put("receipt", "已开启 $durLabel 倒计时")
            },
            widget = widget
        )
    }

    private fun executeMapHandoff(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val name = argStr(request.args, "name") ?: argStr(request.args, "query") ?: "目的地"
        val lat = argDouble(request.args, "latitude") ?: argDouble(request.args, "endLatitude")
        val lon = argDouble(request.args, "longitude") ?: argDouble(request.args, "endLongitude")
        val mode = argStr(request.args, "mode") ?: "driving"
        val widget = DotUIWidget(
            id = "wdg-map-${UUID.randomUUID().toString().take(8)}",
            kind = "map_handoff",
            title = name,
            subtitle = argStr(request.args, "address") ?: "点击下方地图应用即刻发起导航",
            payload = mapOf(
                "name" to name,
                "amapUrl" to DotAndroidHandoffUrlBuilder.amapUrl(name, lat, lon, mode),
                "baiduUrl" to DotAndroidHandoffUrlBuilder.baiduMapsUrl(name, lat, lon, mode),
                "appleMapsUrl" to DotAndroidHandoffUrlBuilder.geoUrl(name, lat, lon),
                "googleUrl" to DotAndroidHandoffUrlBuilder.googleMapsUrl(name, lat, lon)
            )
        )
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject { put("name", name); put("ready", true) },
            widget = widget
        )
    }

    private fun executeMusicHandoff(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val query = argStr(request.args, "query") ?: argStr(request.args, "title") ?: "我的音乐"
        val widget = DotUIWidget(
            id = "wdg-music-${UUID.randomUUID().toString().take(8)}",
            kind = "music_card",
            title = query,
            subtitle = "点击下方一键拉起音乐应用播放",
            payload = mapOf(
                "songTitle" to query,
                "query" to query,
                "neteaseUrl" to DotAndroidHandoffUrlBuilder.neteaseMusicUrl(query),
                "qqMusicUrl" to DotAndroidHandoffUrlBuilder.qqMusicUrl(query),
                "hasLocalControls" to "false"
            )
        )
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject { put("query", query); put("handoffOnly", true) },
            widget = widget
        )
    }

    private suspend fun executeCalendarQuery(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        if (!calendarManager.hasReadPermission()) {
            return DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "未授权系统日历读取权限")
        }
        val query = argStr(request.args, "query")?.lowercase().orEmpty()
        val events = calendarManager.fetchSevenDayEvents().filter { obj ->
            if (query.isEmpty()) true
            else (obj["title"]?.jsonPrimitive?.contentOrNull?.lowercase()?.contains(query) == true)
        }
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("count", events.size)
                put("events", JsonArray(events))
            }
        )
    }

    private suspend fun executeCalendarCreate(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val title = argStr(request.args, "title") ?: "Dot 日程"
        return runCatching {
            val receipt = calendarManager.createCalendarEvent(
                title = title,
                startIso = argStr(request.args, "startIso"),
                endIso = argStr(request.args, "endIso"),
                notes = argStr(request.args, "notes"),
                location = argStr(request.args, "location")
            )
            DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = true,
                result = buildJsonObject { put("ok", true); put("receipt", receipt) }
            )
        }.getOrElse { err ->
            DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = err.message ?: "日历写入失败")
        }
    }

    private suspend fun executeContactsSearch(request: DotDeviceToolRequest): DotDeviceToolResultPayload = withContext(Dispatchers.IO) {
        val query = argStr(request.args, "query")
            ?: return@withContext DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "请提供联系人关键词")
        if (!hasContactsPermission()) {
            return@withContext DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "未开启通讯录权限")
        }
        val matches = mutableListOf<JsonObject>()
        var firstName: String? = null
        var firstPhone: String? = null
        var firstEmail: String? = null
        runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(
                uri,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val phoneIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && matches.size < 5) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val phone = if (phoneIdx >= 0) cursor.getString(phoneIdx).orEmpty() else ""
                    if (firstName == null) {
                        firstName = name
                        firstPhone = phone
                    }
                    matches.add(buildJsonObject {
                        put("displayName", name)
                        put("phone", phone)
                    })
                }
            }
        }
        val widget = firstName?.let { name ->
            val payload = mutableMapOf("displayName" to name)
            firstPhone?.takeIf { it.isNotBlank() }?.let { phone ->
                payload["phone"] = phone
                payload["callUrl"] = DotAndroidHandoffUrlBuilder.phoneCallUrl(phone)
                payload["smsUrl"] = DotAndroidHandoffUrlBuilder.smsUrl(phone)
            }
            firstEmail?.takeIf { it.isNotBlank() }?.let { email ->
                payload["email"] = email
                payload["mailUrl"] = DotAndroidHandoffUrlBuilder.mailtoUrl(email)
            }
            DotUIWidget(
                id = "wdg-contact-${UUID.randomUUID().toString().take(8)}",
                kind = "contact_card",
                title = name,
                subtitle = firstPhone ?: "",
                payload = payload
            )
        }
        DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("count", matches.size)
                put("contacts", JsonArray(matches))
            },
            widget = widget
        )
    }

    fun openExternalUri(raw: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun executeShortcutsList(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val names = DotAndroidShortcutCatalog.prebuiltRecipes.map { JsonPrimitive(it.name) }
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("ok", true)
                put("enabled", shortcutsEnabled)
                put("count", names.size)
                put("shortcuts", JsonArray(names))
            }
        )
    }

    private fun executeShortcutRecipes(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val rows = DotAndroidShortcutCatalog.prebuiltRecipes.map { r ->
            buildJsonObject {
                put("id", r.id)
                put("name", r.name)
                put("title", r.title)
                put("summary", r.summary)
                put("category", r.category)
            }
        }
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("ok", true)
                put("count", rows.size)
                put("recipes", JsonArray(rows))
            }
        )
    }

    private fun executeShortcutRun(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val name = argStr(request.args, "name") ?: argStr(request.args, "shortcutName")
            ?: return DotDeviceToolResultPayload(requestId = request.requestId, ok = false, error = "缺少快捷指令名称")
        val input = argStr(request.args, "input") ?: argStr(request.args, "shortcutInput")
        val targetUri = DotAndroidShortcutCatalog.resolveActionUri(name, input)
        if (targetUri != null) {
            openExternalUri(targetUri)
        }
        val payload = mutableMapOf("shortcutName" to name)
        if (!input.isNullOrBlank()) payload["shortcutInput"] = input
        if (targetUri != null) payload["shortcutUrl"] = targetUri
        val widget = DotUIWidget(
            id = "wdg-sc-${UUID.randomUUID().toString().take(8)}",
            kind = "shortcut_card",
            title = name,
            subtitle = if (targetUri != null) "已尝试拉起对应手机能力" else "已备好联动动作卡片",
            primaryLabel = "执行动作",
            payload = payload
        )
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject { put("ok", true); put("shortcutName", name) },
            widget = widget
        )
    }

    private suspend fun executeComboTool(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val jsonStr = argStr(request.args, "comboStepsJson")
        val receipt = executeComboStepsJson(jsonStr)
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject { put("ok", true); put("receipt", receipt) }
        )
    }

    fun executeShortcutFromConfirm(payload: Map<String, String>): String {
        val name = payload["shortcutName"] ?: payload["title"] ?: "快捷联动"
        val input = payload["shortcutInput"]
        val uri = DotAndroidShortcutCatalog.resolveActionUri(name, input)
        if (uri != null) {
            openExternalUri(uri)
        }
        return "已执行快捷联动「$name」"
    }

    suspend fun executeComboFromConfirm(payload: Map<String, String>): String {
        return executeComboStepsJson(payload["comboStepsJson"])
    }

    private suspend fun executeComboStepsJson(stepsJson: String?): String {
        val steps = DotComboActionPlan.parse(stepsJson)
        if (steps.isEmpty()) return "未解析到可执行的联动动作"
        val receipts = mutableListOf<String>()
        var okCount = 0
        for (step in steps) {
            when (step.type) {
                "calendar_create" -> {
                    val res = runCatching {
                        calendarManager.createCalendarEvent(
                            title = step.title ?: "Dot 日程",
                            startIso = step.startIso,
                            endIso = step.endIso,
                            notes = step.notes,
                            location = step.location
                        )
                    }
                    res.onSuccess {
                        okCount += 1
                        receipts.add(it)
                    }.onFailure {
                        receipts.add("日程写入未完成：${it.message ?: "未授权"}")
                    }
                }
                "alarm_create" -> {
                    val zdt = parseZonedDateTime(step.fireIso) ?: ZonedDateTime.now().plusMinutes(10)
                    launchAlarmIntent(title = step.title ?: "Dot 闹钟", hour = zdt.hour, minute = zdt.minute)
                    okCount += 1
                    receipts.add("已设闹钟 ${zdt.format(DateTimeFormatter.ofPattern("HH:mm"))}")
                }
                "timer_create" -> {
                    val sec = (step.durationSeconds ?: 0.0).toInt()
                    if (sec >= 5) {
                        launchTimerIntent(title = step.title ?: "Dot 倒计时", seconds = sec)
                        okCount += 1
                        receipts.add("已开 ${sec}s 倒计时")
                    }
                }
                "map_handoff" -> {
                    val dest = step.destination ?: step.location ?: step.title ?: "目的地"
                    openExternalUri(DotAndroidHandoffUrlBuilder.amapUrl(dest, null, null))
                    okCount += 1
                    receipts.add("已拉起「$dest」导航")
                }
                "music_handoff" -> {
                    val q = step.query ?: step.title ?: "音乐"
                    openExternalUri(DotAndroidHandoffUrlBuilder.neteaseMusicUrl(q))
                    okCount += 1
                    receipts.add("已拉起音乐「$q」")
                }
                "shortcut_run" -> {
                    val scName = step.shortcutName ?: step.title ?: "快捷联动"
                    DotAndroidShortcutCatalog.resolveActionUri(scName, step.shortcutInput)?.let { openExternalUri(it) }
                    okCount += 1
                    receipts.add("已准备「$scName」")
                }
            }
        }
        return "已按序完成 $okCount/${steps.size} 项：${receipts.joinToString("；")}"
    }

    private suspend fun executeClipboardRead(request: DotDeviceToolRequest): DotDeviceToolResultPayload =
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    ?: return@withContext DotDeviceToolResultPayload(
                        requestId = request.requestId,
                        ok = false,
                        error = "当前设备无法访问剪贴板服务"
                    )
                val clip = cm.primaryClip
                val rawText = if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                } else {
                    ""
                }
                val capped = rawText.take(16_384)
                val truncated = rawText.length > capped.length
                DotDeviceToolResultPayload(
                    requestId = request.requestId,
                    ok = true,
                    result = buildJsonObject {
                        put("ok", true)
                        put("hasText", capped.isNotEmpty())
                        put("text", capped)
                        put("length", rawText.length)
                        put("truncated", truncated)
                        put(
                            "summary",
                            if (capped.isEmpty()) "剪贴板当前为空" else "已读取剪贴板（${rawText.length} 字）"
                        )
                    }
                )
            }.getOrElse { err ->
                DotDeviceToolResultPayload(
                    requestId = request.requestId,
                    ok = false,
                    error = err.message ?: "读取剪贴板失败"
                )
            }
        }

    private suspend fun executeClipboardWrite(request: DotDeviceToolRequest): DotDeviceToolResultPayload =
        withContext(Dispatchers.Main) {
            val text = argStr(request.args, "text") ?: argStr(request.args, "content")
                ?: return@withContext DotDeviceToolResultPayload(
                    requestId = request.requestId,
                    ok = false,
                    error = "写入剪贴板的文本不能为空"
                )
            val label = argStr(request.args, "label") ?: "DSH Dot"
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    ?: return@withContext DotDeviceToolResultPayload(
                        requestId = request.requestId,
                        ok = false,
                        error = "当前设备无法访问剪贴板服务"
                    )
                cm.setPrimaryClip(ClipData.newPlainText(label, text))
                DotDeviceToolResultPayload(
                    requestId = request.requestId,
                    ok = true,
                    result = buildJsonObject {
                        put("ok", true)
                        put("length", text.length)
                        put("summary", "已写入剪贴板（${text.length} 字）")
                    }
                )
            }.getOrElse { err ->
                DotDeviceToolResultPayload(
                    requestId = request.requestId,
                    ok = false,
                    error = err.message ?: "写入剪贴板失败"
                )
            }
        }

    private fun executeVaultList(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val entries = storage?.loadVaultSecrets()?.filter { it.enabled }.orEmpty()
        val arr = buildJsonArray {
            entries.forEach { entry ->
                val s = entry.summary()
                add(buildJsonObject {
                    put("id", s.id)
                    put("displayName", s.displayName)
                    put("presetId", s.presetId)
                    put("kind", s.kind)
                    put("allowedHosts", buildJsonArray { s.allowedHosts.forEach { add(JsonPrimitive(it)) } })
                    put("baseUrl", s.baseUrl)
                    put("authScheme", s.authScheme)
                    put("maskedPreview", s.maskedPreview)
                    s.note?.takeIf { it.isNotBlank() }?.let { put("note", it) }
                    s.modelHint?.takeIf { it.isNotBlank() }?.let { put("modelHint", it) }
                })
            }
        }
        return DotDeviceToolResultPayload(
            requestId = request.requestId,
            ok = true,
            result = buildJsonObject {
                put("ok", true)
                put("count", entries.size)
                put("services", arr)
            }
        )
    }

    private suspend fun executeVaultHttp(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val rawRef = argStr(request.args, "secretRef")
            ?: argStr(request.args, "service")
            ?: argStr(request.args, "alias")
            ?: ""
        val targetId = DotVaultSecurityGuard.sanitizeAlias(rawRef)
        val allEntries = storage?.loadVaultSecrets().orEmpty()
        val allSecrets = allEntries.map { it.secretValue }
        val entry = allEntries.firstOrNull { it.enabled && it.id == targetId }
            ?: return DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                code = "vault_not_found",
                error = "手机凭据库未找到已启用的「$rawRef」"
            )

        val method = (argStr(request.args, "method") ?: "GET").trim().uppercase(Locale.ROOT)
        val urlOrPath = argStr(request.args, "url") ?: argStr(request.args, "path")
        val query = (request.args["query"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }?.toMap()?.takeIf { it.isNotEmpty() }
        val body = request.args["body"]?.let { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotEmpty() }
                else -> el.toString()
            }
        }
        val contentType = argStr(request.args, "contentType")
        val extraHeaders = (request.args["headers"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }?.toMap()?.takeIf { it.isNotEmpty() }
        val readOnly = (request.args["readOnly"] as? JsonPrimitive)?.booleanOrNull == true

        val uri = try {
            DotVaultSecurityGuard.resolveAndValidateUrl(entry, urlOrPath, query)
        } catch (t: Throwable) {
            return DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                code = "invalid_request",
                error = DotVaultSecurityGuard.redactSecrets(t.message ?: "请求地址无效", allSecrets)
            )
        }

        val needsConfirm = DotVaultSecurityGuard.requiresSentinelConfirmForHttp(entry, method, uri, body)
            || (readOnly && entry.presetId == "flomo_webhook" && method == "POST")
        if (needsConfirm) {
            val summary = "${entry.displayName} $method ${uri.path ?: ""}".trim()
            return DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                code = "confirmation_required",
                error = "该外部写入操作受手机 Sentinel 保护，需主人点击准奏卡确认后执行",
                result = buildJsonObject {
                    put("ok", false)
                    put("code", "confirmation_required")
                    put("requiresConfirmation", true)
                    put("secretRef", entry.id)
                    put("displayName", entry.displayName)
                    put("method", method)
                    put("url", uri.toString())
                    put("summary", summary)
                }
            )
        }

        return runCatching {
            val res = vaultHttpClient.executeHttp(
                entry = entry,
                methodRaw = method,
                urlOrPath = urlOrPath,
                query = query,
                body = body,
                contentType = contentType,
                extraCallerHeaders = extraHeaders,
                allSecrets = allSecrets
            )
            DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = true,
                result = buildJsonObject {
                    put("ok", res.ok)
                    put("statusCode", res.statusCode)
                    put("service", entry.id)
                    put("displayName", entry.displayName)
                    put("summary", res.summary)
                    put("fencedBody", res.fencedBody)
                }
            )
        }.getOrElse { err ->
            DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                error = DotVaultSecurityGuard.redactSecrets(err.message ?: "请求失败", allSecrets)
            )
        }
    }

    private suspend fun executeVaultMcp(request: DotDeviceToolRequest): DotDeviceToolResultPayload {
        val rawRef = argStr(request.args, "secretRef")
            ?: argStr(request.args, "service")
            ?: argStr(request.args, "alias")
            ?: ""
        val targetId = DotVaultSecurityGuard.sanitizeAlias(rawRef)
        val allEntries = storage?.loadVaultSecrets().orEmpty()
        val allSecrets = allEntries.map { it.secretValue }
        val entry = allEntries.firstOrNull { it.enabled && it.kind == "mcp" && it.id == targetId }
            ?: return DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                code = "vault_not_found",
                error = "手机凭据库未找到已启用的 MCP 服务「$rawRef」"
            )

        val action = (argStr(request.args, "action") ?: "call_tool").trim()
        val toolName = argStr(request.args, "toolName") ?: argStr(request.args, "tool")
        val arguments = request.args["arguments"] as? JsonObject
        if (DotVaultSecurityGuard.requiresSentinelConfirmForMcp(action, toolName)) {
            val summary = "${entry.displayName} MCP · ${toolName ?: action}"
            return DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                code = "confirmation_required",
                error = "该外部 MCP 写入操作受手机 Sentinel 保护，需主人点击准奏卡确认后执行",
                result = buildJsonObject {
                    put("ok", false)
                    put("code", "confirmation_required")
                    put("requiresConfirmation", true)
                    put("secretRef", entry.id)
                    put("displayName", entry.displayName)
                    put("action", action)
                    put("toolName", toolName.orEmpty())
                    put("summary", summary)
                }
            )
        }

        return runCatching {
            val res = vaultHttpClient.callMcp(entry, action, toolName, arguments, allSecrets)
            DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = true,
                result = buildJsonObject {
                    put("ok", res.ok)
                    put("service", entry.id)
                    put("displayName", entry.displayName)
                    put("summary", res.summary)
                    put("fencedResult", res.fencedResult)
                    res.toolCount?.let { put("toolCount", it) }
                }
            )
        }.getOrElse { err ->
            DotDeviceToolResultPayload(
                requestId = request.requestId,
                ok = false,
                error = DotVaultSecurityGuard.redactSecrets(err.message ?: "MCP 调用失败", allSecrets)
            )
        }
    }
}
