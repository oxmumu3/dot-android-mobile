package ai.finvo.dot.mobile.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ai.finvo.dot.mobile.core.DotStandaloneEndpointConfig
import ai.finvo.dot.mobile.core.DotVaultPresetCatalog
import ai.finvo.dot.mobile.core.DotVaultSecretEntry
import ai.finvo.dot.mobile.core.DotVaultSecurityGuard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ai.finvo.dot.mobile.core.DotAppearancePreference
import ai.finvo.dot.mobile.core.DotRouteKind
import ai.finvo.dot.mobile.core.DotStoreViewModel
import kotlinx.coroutines.launch

@Composable
fun ConnectSettingsScreen(
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showOpenSourceNotices by remember { mutableStateOf(false) }

    val calendarLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.READ_CALENDAR] == true) {
            store.authorizeAndSyncCalendar()
        } else {
            store.refreshPhonePermissions()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        store.refreshPhonePermissions()
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        store.refreshPhonePermissions()
        store.syncDeviceCapabilitiesToBridge()
    }

    val folderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            store.mountWorkspaceFolder(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        DotEditorialGreeting(
            leadMuted = "手机与电脑的加密牵手，",
            mainLine = "随时可调分寸、外观或断联重绑。",
            palette = palette
        )

        // 1. Desktop Connection Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dotPrimarySurfaceCard(palette)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                val state = when {
                    uiState.isReconnecting -> "run"
                    uiState.activeBaseUrl != null -> "done"
                    uiState.savedConnection != null -> "wait"
                    else -> "quiet"
                }
                DotPulseIndicator(state = state, size = 6.5.dp, palette = palette)
                Text(
                    text = uiState.savedConnection?.deviceName ?: "手机单机记事模式",
                    style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = uiState.routeKind.label,
                    style = dotBodyStyle(size = 11.5.sp, color = palette.statusColor(state), weight = FontWeight.Medium)
                )
            }

            if (!uiState.activeBaseUrl.isNullOrBlank()) {
                Text(
                    text = "当前通道路由：${uiState.activeBaseUrl}",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = if (uiState.savedConnection != null) "电脑当前休眠或离线，新指令暂存本机，唤醒后自动补投。" else "尚未配对电脑，可随时扫码或输 6 位码连上。",
                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (uiState.savedConnection != null) {
                    DotPrimaryCapsule(
                        title = if (uiState.isReconnecting) "重连中…" else "立即重连",
                        enabled = !uiState.isReconnecting,
                        palette = palette,
                        onClick = { scope.launch { store.reconnectAndRefresh(silent = false) } }
                    )
                    DotSecondaryCapsule(
                        title = "重新配对",
                        palette = palette,
                        onClick = { store.replayOnboarding() }
                    )
                    DotLinkButton(
                        title = "断开",
                        palette = palette,
                        color = palette.statusOverdue,
                        onClick = { store.disconnectComputer() }
                    )
                } else {
                    DotPrimaryCapsule(
                        title = "配对电脑工作台",
                        palette = palette,
                        onClick = { store.replayOnboarding() }
                    )
                }
            }

            if (uiState.savedConnections.isNotEmpty()) {
                HorizontalDivider(color = palette.hairline)
                val activeId = uiState.activeHostId ?: uiState.savedConnection?.stableHostId
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "多台电脑工作台（${uiState.savedConnections.size} 台已配对）",
                            style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                        )
                        Text(
                            text = "多台后台同时守候在线，主力离线自动切备用机（如家里常开 Mac Mini）。",
                            style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                        )
                    }
                    DotSecondaryCapsule(
                        title = "+ 配对新电脑",
                        palette = palette,
                        onClick = { store.replayOnboarding() }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.savedConnections.forEachIndexed { idx, conn ->
                        val hid = conn.stableHostId
                        val isActive = hid == activeId
                        val live = uiState.hostStatuses[hid]
                        val online = live?.reachable ?: (isActive && !uiState.activeBaseUrl.isNullOrBlank())
                        val pendingCount = live?.pendingApprovalCount ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isActive) palette.cardFront else palette.subtleFill)
                                .border(
                                    BorderStroke(1.dp, if (isActive) palette.borderStrong else palette.hairline),
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DotPulseIndicator(state = if (online) "done" else "quiet", size = 6.dp, palette = palette)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = buildString {
                                        append(conn.deviceName)
                                        if (idx == 0) append(" · 主力")
                                        if (isActive) append(" · 当前")
                                    },
                                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                                )
                                Text(
                                    text = buildString {
                                        append(if (online) (live?.routeKind?.label ?: "在线") else "离线或休眠")
                                        if (pendingCount > 0) append(" · $pendingCount 待准奏")
                                    },
                                    style = dotBodyStyle(size = 11.sp, color = if (pendingCount > 0) palette.statusWait else palette.inkTertiary)
                                )
                            }
                            if (!isActive) {
                                DotLinkButton(
                                    title = "切换",
                                    palette = palette,
                                    onClick = { scope.launch { store.switchActiveHost(hid) } }
                                )
                            }
                            if (idx > 0) {
                                DotLinkButton(
                                    title = "设为主力",
                                    palette = palette,
                                    color = palette.inkSecondary,
                                    onClick = { store.setPrimaryHost(hid) }
                                )
                            }
                            DotLinkButton(
                                title = "移除",
                                palette = palette,
                                color = palette.statusOverdue,
                                onClick = { store.removeHost(hid) }
                            )
                        }
                    }
                }
                if (uiState.savedConnections.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("主力断线自动切备用电脑", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                            Text("主力电脑合盖或离线时，优先无缝切到在线的备用电脑工作台", style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                        }
                        DotSwitchControl(
                            checked = uiState.autoFailoverEnabled,
                            onCheckedChange = { store.setAutoFailoverEnabled(it) },
                            palette = palette,
                            onText = "开启",
                            offText = "关闭"
                        )
                    }
                }
            }
        }

        // 2. Rhythm & Proactive Controls
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DotSectionHeader(title = "主动节律与打扰分寸", palette = palette)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("早报时段", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                    Spacer(Modifier.weight(1f))
                    DotInlineBlankDropdown(
                        value = snap.rhythm.morningTime.ifBlank { "08:30" },
                        options = listOf("08:00" to "08:00", "08:30" to "08:30", "09:00" to "09:00", "09:30" to "09:30"),
                        palette = palette,
                        onSelect = { store.updateRhythmPatch(mapOf("morningTime" to it)) }
                    )
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("平时打扰", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                    Spacer(Modifier.weight(1f))
                    DotInlineBlankDropdown(
                        value = when (snap.rhythm.interruptLevel) {
                            null, "", "decision_only" -> "only_decision"
                            else -> snap.rhythm.interruptLevel
                        },
                        options = listOf(
                            "only_decision" to "仅拍板时提醒",
                            "quiet_all" to "先别打扰我"
                        ),
                        palette = palette,
                        onSelect = { store.updateRhythmPatch(mapOf("interruptLevel" to it)) }
                    )
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("参谋后台预办", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text("收到重要邮件或约定前先起草好初稿供你拍板", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                    }
                    DotSwitchControl(
                        checked = snap.proactiveSettings.autoPrebake,
                        onCheckedChange = { want ->
                            store.updateProactiveSettings(snap.proactiveSettings.copy(autoPrebake = want))
                        },
                        palette = palette,
                        onText = "开启",
                        offText = "关闭"
                    )
                }

                snap.backgroundHealthBanner?.let { bgBanner ->
                    HorizontalDivider(color = palette.hairline)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.padding(top = 5.dp)) {
                            DotPulseIndicator(state = "wait", palette = palette, size = 6.dp)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(bgBanner.summary, style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                            Text(bgBanner.hint, style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary))
                        }
                        DotSecondaryCapsule(
                            title = "忽略",
                            palette = palette,
                            onClick = { store.dismissBackgroundFailureBanner() }
                        )
                    }
                }
            }
        }

        // 3. Phone Native Capabilities
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DotSectionHeader(title = "本机系统协同", palette = palette)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                var showStandaloneDialog by remember { mutableStateOf(false) }
                val standaloneCfg = uiState.standaloneConfig
                val standaloneReady = standaloneCfg.isReady
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DotPulseIndicator(state = if (standaloneReady) "done" else "quiet", size = 6.dp, palette = palette)
                            Text("本机独立接口", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        }
                        Text(
                            text = if (standaloneReady) {
                                val label = standaloneCfg.modeAndEffortSummary
                                when {
                                    standaloneCfg.preferStandaloneMode -> "手机独立模式已锁定（$label）· 当前优先在手机本机运行，支持离线计算、搜网与凭据库"
                                    standaloneCfg.useWhenMacOffline -> "已就绪（$label）· 未连电脑或合盖时自动接棒，支持离线计算、搜网与本机能力"
                                    else -> "已就绪（$label）· 单机模式启用"
                                }
                            } else {
                                "一步粘贴个人访问令牌即可开启，无电脑或合盖时直接运行对话、联网查证、文档解析与本机能力"
                            },
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    DotSecondaryCapsule(
                        title = if (standaloneReady) "已就绪" else "一步配置",
                        palette = palette,
                        onClick = { showStandaloneDialog = true }
                    )
                }

                if (showStandaloneDialog) {
                    val clipboard = LocalClipboardManager.current
                    var urlInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.baseUrl) }
                    var keyInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.apiKey) }
                    var modelInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.model) }
                    var labelInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.displayLabel.orEmpty()) }
                    var enabledInput by remember(showStandaloneDialog) { mutableStateOf(if (standaloneCfg.trimmedApiKey.isBlank() && standaloneCfg.baseUrl.isBlank()) true else standaloneCfg.enabled) }
                    var offlineFallbackInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.useWhenMacOffline) }
                    var preferModeInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.preferStandaloneMode) }
                    var reasoningModeInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.reasoningMode) }
                    var reasoningEffortInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.normalizedReasoningEffort) }
                    var voiceReplyInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.voiceReplyEnabled) }
                    var ttsVoiceInput by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.ttsVoice) }
                    var showAdvanced by remember(showStandaloneDialog) { mutableStateOf(standaloneCfg.baseUrl.isNotBlank() || standaloneCfg.model.isNotBlank()) }
                    var probeText by remember(showStandaloneDialog) { mutableStateOf<String?>(null) }
                    var isProbing by remember(showStandaloneDialog) { mutableStateOf(false) }

                    fun buildDraft() = DotStandaloneEndpointConfig(
                        enabled = enabledInput,
                        useWhenMacOffline = offlineFallbackInput,
                        preferStandaloneMode = preferModeInput,
                        baseUrl = urlInput.trim(),
                        apiKey = keyInput.trim(),
                        model = modelInput.trim(),
                        displayLabel = labelInput.trim().ifEmpty { null },
                        reasoningMode = reasoningModeInput,
                        reasoningEffort = reasoningEffortInput,
                        voiceReplyEnabled = voiceReplyInput,
                        ttsVoice = ttsVoiceInput
                    )

                    AlertDialog(
                        onDismissRequest = { showStandaloneDialog = false },
                        title = { Text("本机独立接口", style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary)) },
                        text = {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "直接粘贴个人访问令牌（API Key）即可生效，无需手填地址与模型；请求由本机直发，零中转服务器。",
                                    style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                                )
                                DotSecondaryCapsule(
                                    title = "粘贴剪贴板令牌（自动识别）",
                                    palette = palette,
                                    onClick = {
                                        val clip = clipboard.getText()?.text.orEmpty()
                                        val parsed = DotStandaloneEndpointConfig.parseConfigText(clip)
                                        if (parsed != null) {
                                            urlInput = parsed.baseUrl
                                            keyInput = parsed.apiKey
                                            modelInput = parsed.model
                                            labelInput = parsed.displayLabel.orEmpty()
                                            enabledInput = true
                                            probeText = if (parsed.baseUrl.isBlank()) {
                                                "已自动识别剪贴板访问令牌，直接点「保存并启用」即可。"
                                            } else {
                                                "已从剪贴板识别并填入完整配置，可先测试连通再保存。"
                                            }
                                        } else {
                                            probeText = "剪贴板未识别到有效令牌（直接复制 sk-... 令牌即可）。"
                                        }
                                    }
                                )
                                OutlinedTextField(
                                    value = keyInput,
                                    onValueChange = { keyInput = it },
                                    label = { Text("访问令牌（API Key）") },
                                    placeholder = { Text("粘贴 sk-... 令牌即可使用") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (reasoningModeInput != "deep") {
                                        DotPrimaryCapsule(title = "标准快捷 · 看图/搜网", palette = palette, onClick = { reasoningModeInput = "fast" })
                                        DotSecondaryCapsule(title = "旗舰深度", palette = palette, onClick = { reasoningModeInput = "deep" })
                                    } else {
                                        DotSecondaryCapsule(title = "标准快捷 · 看图/搜网", palette = palette, onClick = { reasoningModeInput = "fast" })
                                        DotPrimaryCapsule(title = "旗舰深度", palette = palette, onClick = { reasoningModeInput = "deep" })
                                    }
                                }
                                Text("推理深度（思考算力）", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    listOf(
                                        "max" to "极致 Max",
                                        "high" to "深度 High",
                                        "low" to "轻量 Low",
                                        "none" to "关闭思考",
                                        "auto" to "默认"
                                    ).forEach { (key, title) ->
                                        if (reasoningEffortInput == key) {
                                            DotPrimaryCapsule(title = title, palette = palette, onClick = { reasoningEffortInput = key })
                                        } else {
                                            DotSecondaryCapsule(title = title, palette = palette, onClick = { reasoningEffortInput = key })
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("启用本机独立接口", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary), modifier = Modifier.weight(1f))
                                    Switch(checked = enabledInput, onCheckedChange = { enabledInput = it })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("电脑离线时自动接棒", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary), modifier = Modifier.weight(1f))
                                    Switch(checked = offlineFallbackInput, onCheckedChange = { offlineFallbackInput = it })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("仅用手机独立模式（电脑在线也走本机）", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary))
                                        Text("适合在家测试手机独立接口或离线凭据库；关闭即恢复优先连电脑", style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                                    }
                                    Switch(checked = preferModeInput, onCheckedChange = { preferModeInput = it })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("单机回复自动语音朗读", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary), modifier = Modifier.weight(1f))
                                    Switch(checked = voiceReplyInput, onCheckedChange = { voiceReplyInput = it })
                                }
                                if (voiceReplyInput) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (ttsVoiceInput != "tide") {
                                            DotPrimaryCapsule(title = "女声清朗", palette = palette, onClick = { ttsVoiceInput = "stella" })
                                            DotSecondaryCapsule(title = "男声沉稳", palette = palette, onClick = { ttsVoiceInput = "tide" })
                                        } else {
                                            DotSecondaryCapsule(title = "女声清朗", palette = palette, onClick = { ttsVoiceInput = "stella" })
                                            DotPrimaryCapsule(title = "男声沉稳", palette = palette, onClick = { ttsVoiceInput = "tide" })
                                        }
                                    }
                                }
                                DotLinkButton(
                                    title = if (showAdvanced) "收起自定义端点与模型" else "自定义兼容端点与模型（进阶）",
                                    palette = palette,
                                    color = palette.inkTertiary,
                                    onClick = { showAdvanced = !showAdvanced }
                                )
                                AnimatedVisibility(visible = showAdvanced) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = urlInput,
                                            onValueChange = { urlInput = it },
                                            label = { Text("自定义 HTTPS 端点（留空走默认直连）") },
                                            placeholder = { Text("https://api.example.com/v1") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = modelInput,
                                            onValueChange = { modelInput = it },
                                            label = { Text("自定义服务标识（留空按档位自动匹配）") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = labelInput,
                                            onValueChange = { labelInput = it },
                                            label = { Text("备注名称（可选）") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                if (!probeText.isNullOrBlank()) {
                                    Text(
                                        probeText.orEmpty(),
                                        style = dotBodyStyle(
                                            size = 11.5.sp,
                                            color = if (probeText!!.contains("连通正常") || probeText!!.contains("已自动识别") || probeText!!.contains("已从剪贴板")) palette.statusDone else palette.inkSecondary
                                        )
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DotSecondaryCapsule(
                                        title = if (isProbing) "测试中…" else "测试连通",
                                        enabled = !isProbing,
                                        palette = palette,
                                        onClick = {
                                            val draft = buildDraft()
                                            if (draft.chatCompletionsUrl == null || (draft.trimmedApiKey.isEmpty() && !DotStandaloneEndpointConfig.isLocalHostUrl(draft.effectiveBaseUrl))) {
                                                probeText = "请先粘贴访问令牌（API Key）。"
                                            } else {
                                                isProbing = true
                                                probeText = "正在探测连通性…"
                                                scope.launch {
                                                    val res = store.probeStandaloneEndpointConfig(draft)
                                                    isProbing = false
                                                    probeText = res.summary
                                                }
                                            }
                                        }
                                    )
                                    if (standaloneCfg.trimmedApiKey.isNotBlank() || standaloneCfg.baseUrl.isNotBlank()) {
                                        DotLinkButton(
                                            title = "清除",
                                            palette = palette,
                                            color = palette.statusOverdue,
                                            onClick = {
                                                store.clearStandaloneEndpointConfig()
                                                showStandaloneDialog = false
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val draft = buildDraft()
                                if (draft.chatCompletionsUrl == null || (draft.trimmedApiKey.isEmpty() && !DotStandaloneEndpointConfig.isLocalHostUrl(draft.effectiveBaseUrl))) {
                                    probeText = "请先粘贴访问令牌（API Key）。"
                                } else {
                                    store.saveStandaloneEndpointConfig(draft)
                                    showStandaloneDialog = false
                                }
                            }) { Text("保存并启用") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showStandaloneDialog = false }) { Text("关闭") }
                        }
                    )
                }

                HorizontalDivider(color = palette.hairline)

                var showVaultDialog by remember { mutableStateOf(false) }
                val vaultList = uiState.vaultSecretSummaries
                val vaultEnabledCount = vaultList.count { it.enabled }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DotPulseIndicator(state = if (vaultEnabledCount > 0) "done" else "quiet", size = 6.dp, palette = palette)
                            Text("个人服务凭据库（离线直连）", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        }
                        Text(
                            text = if (vaultList.isEmpty()) {
                                "加密存入 Slack / flomo / GitHub / Notion / 滴答 / 飞书 令牌，电脑在线与离线均可直读与准奏调用"
                            } else {
                                "已启用 $vaultEnabledCount 项（${vaultList.filter { it.enabled }.take(4).joinToString("、") { it.displayName }}）· 电脑在线/离线均可零暴露直连"
                            },
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    DotSecondaryCapsule(
                        title = if (vaultEnabledCount > 0) "管理 ($vaultEnabledCount)" else "添加服务",
                        palette = palette,
                        onClick = { showVaultDialog = true }
                    )
                }

                if (showVaultDialog) {
                    val clipboard = LocalClipboardManager.current
                    var presetId by remember(showVaultDialog) { mutableStateOf("slack") }
                    var aliasInput by remember(showVaultDialog) { mutableStateOf("slack") }
                    var nameInput by remember(showVaultDialog) { mutableStateOf("Slack") }
                    var secretInput by remember(showVaultDialog) { mutableStateOf("") }
                    var customUrlInput by remember(showVaultDialog) { mutableStateOf("") }
                    var noteInput by remember(showVaultDialog) { mutableStateOf("") }
                    var probeMsg by remember(showVaultDialog) { mutableStateOf<String?>(null) }
                    var isProbingVault by remember(showVaultDialog) { mutableStateOf(false) }
                    val activePreset = DotVaultPresetCatalog.preset(presetId)

                    fun selectPreset(id: String) {
                        presetId = id
                        DotVaultPresetCatalog.preset(id)?.let { p ->
                            aliasInput = p.defaultAlias
                            nameInput = p.title
                            customUrlInput = if (id == "custom_rest" || id == "custom_mcp") "" else p.baseUrl
                        }
                        secretInput = ""
                        noteInput = ""
                    }

                    fun buildVaultDraft(): DotVaultSecretEntry? {
                        val p = DotVaultPresetCatalog.preset(presetId)
                        val kind = p?.kind ?: "rest"
                        val scheme = p?.authScheme ?: "bearer"
                        val cleanSecret = secretInput.trim()
                        val rawUrl = customUrlInput.trim()
                        val baseUrl = if (scheme == "webhook_url") (p?.baseUrl ?: "") else rawUrl.ifEmpty { p?.baseUrl ?: "" }
                        val hosts = if (scheme == "webhook_url") {
                            DotVaultSecurityGuard.normalizeAllowedHosts(p?.allowedHosts.orEmpty(), cleanSecret)
                        } else {
                            DotVaultSecurityGuard.normalizeAllowedHosts(p?.allowedHosts.orEmpty(), baseUrl)
                        }
                        if (hosts.isEmpty()) return null
                        if (scheme != "webhook_url" && kind != "mcp" && cleanSecret.isEmpty()) return null
                        if (scheme == "webhook_url" && cleanSecret.isEmpty()) return null
                        return DotVaultSecretEntry(
                            id = aliasInput.ifBlank { p?.defaultAlias ?: "vault_service" },
                            displayName = nameInput.trim().ifEmpty { p?.title ?: "个人服务" },
                            presetId = presetId,
                            kind = kind,
                            allowedHosts = hosts,
                            baseUrl = baseUrl,
                            authScheme = scheme,
                            authHeaderName = p?.authHeaderName ?: "Authorization",
                            extraHeaders = p?.extraHeaders ?: emptyMap(),
                            secretValue = cleanSecret,
                            note = noteInput.trim().ifEmpty { null },
                            enabled = true
                        ).normalized()
                    }

                    AlertDialog(
                        onDismissRequest = { showVaultDialog = false },
                        title = { Text("个人服务凭据库", style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary)) },
                        text = {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "令牌仅存于本机隔离存储且锁定域名白名单，不暴露给模型正文；外部写操作必经准奏确认。",
                                    style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                                )
                                vaultList.forEach { item ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${item.displayName} (@${item.id})", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                                            Text("${item.maskedPreview} · ${item.allowedHosts.joinToString(",")}", style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                                        }
                                        Switch(checked = item.enabled, onCheckedChange = { store.toggleVaultSecret(item.id, it) })
                                        DotLinkButton(title = "删", palette = palette, color = palette.statusOverdue, onClick = {
                                            store.deleteVaultSecret(item.id)
                                        })
                                    }
                                    HorizontalDivider(color = palette.hairline)
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    DotVaultPresetCatalog.all.forEach { p ->
                                        if (presetId == p.id) {
                                            DotPrimaryCapsule(title = p.title, palette = palette, onClick = { selectPreset(p.id); probeMsg = null })
                                        } else {
                                            DotSecondaryCapsule(title = p.title, palette = palette, onClick = { selectPreset(p.id); probeMsg = null })
                                        }
                                    }
                                }
                                activePreset?.setupHint?.let {
                                    Text(it, style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary))
                                }
                                DotSecondaryCapsule(
                                    title = "粘贴剪贴板令牌（自动识别）",
                                    palette = palette,
                                    onClick = {
                                        val clip = clipboard.getText()?.text.orEmpty()
                                        val det = DotVaultSecurityGuard.detectPresetFromClipboard(clip)
                                        if (det != null) {
                                            selectPreset(det.presetId)
                                            if (det.secretValue.isNotEmpty()) secretInput = det.secretValue
                                            probeMsg = "已自动识别「${DotVaultPresetCatalog.preset(det.presetId)?.title ?: det.presetId}」。"
                                        } else if (clip.isNotBlank()) {
                                            secretInput = clip.trim()
                                            probeMsg = "已填入剪贴板内容，请核对所属服务。"
                                        } else {
                                            probeMsg = "剪贴板为空。"
                                        }
                                    }
                                )
                                OutlinedTextField(
                                    value = secretInput,
                                    onValueChange = { secretInput = it },
                                    label = { Text(if (activePreset?.authScheme == "webhook_url") "专属 Webhook 地址" else "访问令牌 / Token") },
                                    placeholder = { Text(activePreset?.tokenPlaceholder ?: "粘贴令牌") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (presetId == "custom_rest" || presetId == "custom_mcp") {
                                    OutlinedTextField(
                                        value = customUrlInput,
                                        onValueChange = { customUrlInput = it },
                                        label = { Text("公网 HTTPS 地址") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                OutlinedTextField(
                                    value = nameInput,
                                    onValueChange = { nameInput = it },
                                    label = { Text("服务名称") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = aliasInput,
                                    onValueChange = { aliasInput = it },
                                    label = { Text("调用别名（如 slack）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("补充说明（可选）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!probeMsg.isNullOrBlank()) {
                                    Text(probeMsg.orEmpty(), style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DotSecondaryCapsule(
                                        title = if (isProbingVault) "验证中…" else "测试连通",
                                        enabled = !isProbingVault,
                                        palette = palette,
                                        onClick = {
                                            val draft = buildVaultDraft()
                                            if (draft == null) {
                                                probeMsg = "请先填入有效公网 HTTPS 地址与令牌。"
                                            } else {
                                                isProbingVault = true
                                                probeMsg = "正在直连验证…"
                                                scope.launch {
                                                    val res = store.probeVaultSecret(draft)
                                                    isProbingVault = false
                                                    probeMsg = res.summary
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val draft = buildVaultDraft()
                                if (draft == null) {
                                    probeMsg = "请先填入有效凭据。"
                                } else {
                                    store.saveVaultSecret(draft)
                                    probeMsg = "已保存 @${draft.id}。"
                                    secretInput = ""
                                }
                            }) { Text("保存凭据") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showVaultDialog = false }) { Text("关闭") }
                        }
                    )
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("系统日历双向同步", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text(
                            text = if (uiState.phonePermissions.calendarReadGranted) "已授权读写本机日历" else "授权后可在今日时间线并排显示日历事项",
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DotSecondaryCapsule(
                            title = if (uiState.phonePermissions.calendarReadGranted) "同步" else "授权",
                            palette = palette,
                            onClick = {
                                val readOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                                    PackageManager.PERMISSION_GRANTED
                                val writeOk = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (readOk && writeOk) {
                                    store.authorizeAndSyncCalendar()
                                } else {
                                    calendarLauncher.launch(
                                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                                    )
                                }
                            }
                        )
                        if (uiState.phonePermissions.calendarReadGranted) {
                            DotLinkButton(
                                title = "清空",
                                palette = palette,
                                color = palette.inkTertiary,
                                onClick = { store.clearSyncedCalendar() }
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("系统通知栏", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text(
                            text = if (uiState.phonePermissions.notificationsGranted) "已就绪，需要拍板时安静提醒" else "未开启系统通知权限",
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    if (!uiState.phonePermissions.notificationsGranted) {
                        DotSecondaryCapsule(
                            title = "去开启",
                            palette = palette,
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                        )
                    } else {
                        Text("已开启", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.Medium))
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("后台轻量守候", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text("零唤醒锁低耗守候实时事件；关闭时由定时巡检与微信接力", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                    }
                    DotSwitchControl(
                        checked = uiState.phonePermissions.liveGuardEnabled,
                        onCheckedChange = { store.setLiveGuardEnabled(it) },
                        palette = palette,
                        onText = "开启",
                        offText = "省电"
                    )
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("通讯录快捷查找", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text(
                            text = if (store.deviceHub.hasContactsPermission()) "已授权，支持生成拨号与短信快捷卡片" else "仅在你点名查找联系人时检索，不上传整本通讯录",
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    if (!store.deviceHub.hasContactsPermission()) {
                        DotSecondaryCapsule(
                            title = "授权",
                            palette = palette,
                            onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }
                        )
                    } else {
                        Text("已开启", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.Medium))
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "本机挂载目录（${uiState.mountedFolders.size}/3）",
                                style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                            )
                            Text(
                                text = "授权后可检索与读写目录内文稿，自动隔离密钥文件与隐藏配置",
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                            )
                        }
                        DotSecondaryCapsule(
                            title = if (uiState.mountedFolders.size >= 3) "已满" else "挂载目录",
                            enabled = uiState.mountedFolders.size < 3,
                            palette = palette,
                            onClick = { folderTreeLauncher.launch(null) }
                        )
                    }
                    if (uiState.mountedFolders.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            uiState.mountedFolders.forEach { folder ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.subtleFill)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DotPulseIndicator(state = "done", size = 5.5.dp, palette = palette)
                                    Text(
                                        text = folder.name,
                                        style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DotLinkButton(
                                        title = "移除",
                                        palette = palette,
                                        color = palette.inkTertiary,
                                        onClick = { store.unmountWorkspaceFolder(folder.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("本机知识库", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text(
                            text = if (uiState.knowledgeDocCount > 0) {
                                "已收录 ${uiState.knowledgeDocCount} 条本机知识 · 支持中英混合离线检索"
                            } else {
                                "文稿保存与系统分享将自动沉淀至本机离线知识库"
                            },
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
                        )
                    }
                    if (uiState.knowledgeDocCount > 0) {
                        DotLinkButton(
                            title = "清空",
                            palette = palette,
                            color = palette.statusOverdue,
                            onClick = { store.clearLocalKnowledgeIndex() }
                        )
                    } else {
                        Text("就绪", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.Medium))
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("闹钟 · 地图 · 剪贴板 · 宣纸 PDF", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Text("对话一键设闹钟、读写剪贴板、导出宣纸 PDF 及地图/音乐接力", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                    }
                    Text("已就绪", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.Medium))
                }
            }
        }

        // 4. External Connectors Ledger
        var showSuperProductivityDialog by remember { mutableStateOf(false) }
        val connectors = store.connectors()
        if (connectors.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DotSectionHeader(title = "外部信息源与工作区", palette = palette)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    connectors.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DotPulseIndicator(
                                state = if (item.enabled && item.connected) "done" else if (item.connected) "wait" else "quiet",
                                size = 5.5.dp,
                                palette = palette
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                                val sub = item.boundaryNote.ifBlank { item.subtitle }
                                if (sub.isNotBlank()) {
                                    Text(sub, style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary), maxLines = 2)
                                }
                            }
                            if (item.id == "super_productivity" && !uiState.activeBaseUrl.isNullOrBlank()) {
                                DotSecondaryCapsule(
                                    title = if (item.connected) "配置" else "接入",
                                    palette = palette,
                                    onClick = {
                                        showSuperProductivityDialog = true
                                        scope.launch { store.refreshSuperProductivityStatus(probe = true) }
                                    }
                                )
                            }
                            if (item.canToggle) {
                                DotSwitchControl(
                                    checked = item.enabled,
                                    onCheckedChange = { store.toggleConnector(item.id, enabled = !item.enabled) },
                                    palette = palette,
                                    onText = "已连",
                                    offText = "已停"
                                )
                            } else {
                                Text(
                                    text = item.statusText.ifBlank { if (item.connected) "已连" else "未连" },
                                    style = dotBodyStyle(size = 12.sp, color = if (item.connected) palette.statusDone else palette.inkTertiary)
                                )
                            }
                        }
                        if (idx < connectors.lastIndex) {
                            HorizontalDivider(color = palette.hairline)
                        }
                    }
                }
            }
        }

        if (showSuperProductivityDialog) {
            val spStatus = uiState.superProductivityStatus
            var spUrlInput by remember(showSuperProductivityDialog) {
                mutableStateOf(spStatus?.config?.baseUrl ?: "http://127.0.0.1:3876")
            }
            var spTokenInput by remember(showSuperProductivityDialog) { mutableStateOf("") }
            var spFeedback by remember(showSuperProductivityDialog) { mutableStateOf<String?>(null) }
            var spBusy by remember(showSuperProductivityDialog) { mutableStateOf(false) }

            AlertDialog(
                onDismissRequest = { showSuperProductivityDialog = false },
                containerColor = palette.card,
                title = {
                    Text(
                        text = "Super Productivity",
                        style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary)
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "在电脑端 Super Productivity → Settings → Misc 开启 Local REST API（默认 http://127.0.0.1:3876）。若版本需要 Access Token 请粘贴到下方，免令牌版本留空保存即可。",
                            style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                        )
                        OutlinedTextField(
                            value = spUrlInput,
                            onValueChange = { spUrlInput = it },
                            label = { Text("本机接口地址（仅 127.0.0.1 / localhost）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = spTokenInput,
                            onValueChange = { spTokenInput = it },
                            label = { Text(if (spStatus?.config?.hasToken == true) "Access Token（留空保持不变）" else "Access Token（可选）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        spStatus?.let { st ->
                            Text(
                                text = if (st.reachable) {
                                    "本机 REST API 已连通" + (st.todayCount?.let { " · 今日任务 $it 项" } ?: "")
                                } else {
                                    st.error ?: "尚未检测到运行中的 Super Productivity"
                                },
                                style = dotBodyStyle(size = 11.5.sp, color = if (st.reachable) palette.statusDone else palette.inkTertiary)
                            )
                        }
                        spFeedback?.let { msg ->
                            Text(msg, style = dotBodyStyle(size = 12.sp, color = palette.inkPrimary))
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !spBusy,
                        onClick = {
                            spBusy = true
                            scope.launch {
                                val tokenArg = if (spTokenInput.isBlank() && spStatus?.config?.hasToken == true) null else spTokenInput
                                spFeedback = store.configureSuperProductivity(spUrlInput, tokenArg, enabled = true)
                                spBusy = false
                            }
                        }
                    ) {
                        Text(if (spBusy) "测试中…" else "保存并测试", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSuperProductivityDialog = false }) {
                        Text("关闭", style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary))
                    }
                }
            )
        }

        // 5. Collapsed Advanced Protection & Appearance Settings (Unshipping)
        var showAdvancedSettings by remember { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showAdvancedSettings = !showAdvancedSettings }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "进阶保护与外观设置",
                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium),
                    modifier = Modifier.weight(1f)
                )
                if (showAdvancedSettings) {
                    DotIconChevronDown(tint = palette.inkTertiary, size = 12.dp)
                } else {
                    DotIconChevronRight(tint = palette.inkTertiary, size = 12.dp)
                }
            }

            AnimatedVisibility(visible = showAdvancedSettings) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("每日主动新报上限", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(3, 6, 10).forEach { cap ->
                                val picked = snap.proactiveSettings.dailyPushCap == cap
                                Surface(
                                    onClick = {
                                        store.updateProactiveSettings(snap.proactiveSettings.copy(dailyPushCap = cap))
                                    },
                                    shape = CircleShape,
                                    color = if (picked) palette.capsuleBg else palette.cardFront,
                                    border = BorderStroke(1.dp, if (picked) palette.capsuleBg else palette.hairline)
                                ) {
                                    Text(
                                        text = "$cap 条",
                                        style = dotBodyStyle(
                                            size = 11.5.sp,
                                            color = if (picked) palette.capsuleText else palette.inkSecondary,
                                            weight = if (picked) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.hairline)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("后台任务期间防止电脑休眠", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                            Text("夜间整理与后台巡检运行中保持电脑不中断，结束后自动释放", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                        }
                        DotSwitchControl(
                            checked = snap.proactiveSettings.preventIdleSleep,
                            onCheckedChange = { want ->
                                store.updateProactiveSettings(snap.proactiveSettings.copy(preventIdleSleep = want))
                            },
                            palette = palette,
                            onText = "开启",
                            offText = "关闭"
                        )
                    }

                    HorizontalDivider(color = palette.hairline)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("中继推送隐去正文摘要", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                            Text("经中继转发时仅发提醒类别，打开应用再读本地详情", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                        }
                        DotSwitchControl(
                            checked = snap.proactiveSettings.strictRelayPushPrivacy,
                            onCheckedChange = { want ->
                                store.updateProactiveSettings(snap.proactiveSettings.copy(strictRelayPushPrivacy = want))
                            },
                            palette = palette,
                            onText = "开启",
                            offText = "关闭"
                        )
                    }

                    HorizontalDivider(color = palette.hairline)

                    Text("书房纸色与外观", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DotAppearancePreference.entries.forEach { pref ->
                            val active = uiState.appearance == pref
                            Surface(
                                onClick = { store.setAppearance(pref) },
                                shape = CircleShape,
                                color = if (active) palette.capsuleBg else palette.cardFront,
                                border = BorderStroke(1.dp, if (active) palette.capsuleBg else palette.borderStrong),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = pref.label,
                                        style = dotBodyStyle(
                                            size = 12.5.sp,
                                            color = if (active) palette.capsuleText else palette.inkPrimary,
                                            weight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.hairline)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showOpenSourceNotices = true }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("开源组件许可", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                            Text("查看客户端内置字体与第三方开源组件许可声明", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                        }
                        Surface(
                            shape = CircleShape,
                            color = palette.cardFront,
                            border = BorderStroke(1.dp, palette.borderStrong)
                        ) {
                            Text(
                                text = "查看",
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showOpenSourceNotices) {
        AlertDialog(
            onDismissRequest = { showOpenSourceNotices = false },
            containerColor = palette.card,
            title = {
                Text(
                    text = "开源组件许可",
                    style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary)
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "DSH Dot Android 客户端源码采用 GNU AGPL-3.0 协议开源（github.com/oxmumu3/dot-android-mobile），品牌名称与图标素材保留权利；以下为内置字体与第三方开源组件声明：",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                    )

                    Text(
                        text = "Noto Serif CJK SC (dot_editorial_serif_regular.otf)",
                        style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "SIL Open Font License 1.1 · https://github.com/notofonts/noto-cjk",
                        style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                    )
                    Text(
                        text = DOT_ANDROID_OFL11_TEXT,
                        style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary)
                    )

                    HorizontalDivider(color = palette.hairline)

                    Text(
                        text = "Apache License 2.0 开源库",
                        style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "• AndroidX / Jetpack Compose / CameraX / WorkManager (The Android Open Source Project)\n" +
                            "• Kotlinx Coroutines & Kotlinx Serialization (JetBrains s.r.o.)\n" +
                            "• OkHttp (com.squareup.okhttp3:okhttp, Square, Inc.)\n" +
                            "• ZXing Core (com.google.zxing:core, ZXing authors)",
                        style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary)
                    )
                    Text(
                        text = DOT_ANDROID_APACHE2_NOTICE,
                        style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showOpenSourceNotices = false }) {
                    Text("完成", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
                }
            }
        )
    }
}

private const val DOT_ANDROID_OFL11_TEXT = """This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at: http://scripts.sil.org/OFL

SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide development of collaborative font projects, to support the font creation efforts of academic and linguistic communities, and to provide a free and open framework in which fonts may be shared and improved in partnership with others.

The OFL allows the licensed fonts to be used, studied, modified and redistributed freely as long as they are not sold by themselves. The fonts, including any derivative works, can be bundled, embedded, redistributed and/or sold with any software provided that any reserved names are not used by derivative works. The fonts and derivatives, however, cannot be released under any other type of license. The requirement for fonts to remain under this license does not apply to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright Holder(s) under this license and clearly marked as such. This may include source files, build scripts and documentation.
"Reserved Font Name" refers to any names specified as such after the copyright statement(s).
"Original Version" refers to the collection of Font Software components as distributed by the Copyright Holder(s).
"Modified Version" refers to any derivative made by adding to, deleting, or substituting -- in part or in whole -- any of the components of the Original Version, by changing formats or by porting the Font Software to a new environment.
"Author" refers to any designer, engineer, programmer, technical writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining a copy of the Font Software, to use, study, copy, merge, embed, modify, redistribute, and sell modified and unmodified copies of the Font Software, subject to the following conditions:
1) Neither the Font Software nor any of its individual components, in Original or Modified Versions, may be sold by itself.
2) Original or Modified Versions of the Font Software may be bundled, redistributed and/or sold with any software, provided that each copy contains the above copyright notice and this license. These can be included either as stand-alone text files, human-readable headers or in the appropriate machine-readable metadata fields within text or binary files as long as those fields can be easily viewed by the user.
3) No Modified Version of the Font Software may use the Reserved Font Name(s) unless explicit written permission is granted by the corresponding Copyright Holder. This restriction only applies to the primary font name as presented to the users.
4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font Software shall not be used to promote, endorse or advertise any Modified Version, except to acknowledge the contribution(s) of the Copyright Holder(s) and the Author(s) or with their explicit written permission.
5) The Font Software, modified or unmodified, in part or in whole, must be distributed entirely under this license, and must not be distributed under any other license. The requirement for fonts to remain under this license does not apply to any document created using the fonts or their derivatives.

TERMINATION
This license becomes null and void if any of the above conditions are not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

private const val DOT_ANDROID_APACHE2_NOTICE = """Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License."""
