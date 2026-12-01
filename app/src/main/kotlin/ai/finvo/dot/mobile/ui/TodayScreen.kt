package ai.finvo.dot.mobile.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ai.finvo.dot.mobile.core.DotReminderItem
import ai.finvo.dot.mobile.core.DotRouteKind
import ai.finvo.dot.mobile.core.DotScheduleItem
import ai.finvo.dot.mobile.core.DotStoreViewModel
import kotlinx.coroutines.launch

@Composable
fun TodayScreen(
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showBirthdayFold by remember { mutableStateOf(false) }
    var showAddReminder by remember { mutableStateOf(false) }
    var newReminderText by remember { mutableStateOf("") }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.READ_CALENDAR] == true) {
            scope.launch { store.authorizeAndSyncCalendar() }
        }
    }

    val carouselCards = remember(snap.carouselCards, snap.dossiers, snap.messages) {
        store.activeCarouselCards(snap)
    }
    val unreadOutreach = remember(snap.messages) { store.unreadCardProactiveMessages(snap) }
    val birthdayItems = remember(snap.scheduleItems) { snap.scheduleItems.filter { it.isAllDayBirthday == true } }
    val regularSchedule = remember(snap.scheduleItems) { snap.scheduleItems.filter { it.isAllDayBirthday != true } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Subtle editorial status & sync pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val standaloneReady = uiState.standaloneConfig.isReady
            val standalonePreferred = standaloneReady && uiState.standaloneConfig.preferStandaloneMode
            val offlineTakeover = uiState.routeKind == DotRouteKind.OFFLINE_QUEUE && standaloneReady && uiState.standaloneConfig.useWhenMacOffline
            val standaloneSolo = uiState.routeKind == DotRouteKind.SOLO && standaloneReady
            val connState = when {
                uiState.isReconnecting -> "run"
                standalonePreferred || offlineTakeover || standaloneSolo -> "done"
                uiState.routeKind == DotRouteKind.LAN || uiState.routeKind == DotRouteKind.REMOTE -> "done"
                uiState.routeKind == DotRouteKind.OFFLINE_QUEUE -> "wait"
                else -> "quiet"
            }
            val multiHost = uiState.savedConnections.size > 1
            var showHostSwitcherDialog by remember { mutableStateOf(false) }
            val activeHostName = uiState.savedConnection?.deviceName.orEmpty().ifBlank { snap.deviceName }
            val connLabel = when {
                uiState.isReconnecting -> "正在与电脑对表…"
                standalonePreferred || standaloneSolo -> "手机独立模式"
                offlineTakeover -> if (multiHost) "离线 · 手机接棒 ▾" else "离线 · 手机接棒"
                multiHost && activeHostName.isNotBlank() && (uiState.routeKind == DotRouteKind.LAN || uiState.routeKind == DotRouteKind.REMOTE) -> "$activeHostName ▾"
                else -> if (multiHost) "${uiState.routeKind.label} ▾" else uiState.routeKind.label
            }
            Surface(
                onClick = {
                    if (multiHost) {
                        showHostSwitcherDialog = true
                        scope.launch { store.refreshAllHostStatuses() }
                    } else {
                        scope.launch { store.reconnectAndRefresh(silent = false) }
                    }
                },
                shape = CircleShape,
                color = palette.subtleFill
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    DotPulseIndicator(state = connState, size = 5.dp, palette = palette)
                    Text(
                        text = connLabel,
                        style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary)
                    )
                }
            }
            if (showHostSwitcherDialog) {
                val activeId = uiState.activeHostId ?: uiState.savedConnection?.stableHostId
                AlertDialog(
                    onDismissRequest = { showHostSwitcherDialog = false },
                    containerColor = palette.card,
                    title = {
                        Text(
                            text = "切换电脑工作台",
                            style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary)
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "多台电脑同时在后台守候在线；点任意一台立即切换主视野，主力离线时自动接棒。",
                                style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary)
                            )
                            uiState.savedConnections.forEachIndexed { idx, conn ->
                                val hid = conn.stableHostId
                                val isActive = hid == activeId
                                val live = uiState.hostStatuses[hid]
                                val online = live?.reachable ?: (isActive && (uiState.routeKind == DotRouteKind.LAN || uiState.routeKind == DotRouteKind.REMOTE))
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
                                        .clickable {
                                            showHostSwitcherDialog = false
                                            scope.launch { store.switchActiveHost(hid) }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                            style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                                        )
                                        Text(
                                            text = if (online) (live?.routeKind?.label ?: "在线") else "离线或休眠",
                                            style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                                        )
                                    }
                                    if (pendingCount > 0) {
                                        Text(
                                            text = "$pendingCount 待准奏",
                                            style = dotBodyStyle(size = 11.sp, color = palette.statusWait, weight = FontWeight.Medium)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showHostSwitcherDialog = false }) {
                            Text("完成", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
                        }
                    }
                )
            }
            if (uiState.offlineOutboxCount > 0) {
                Surface(shape = CircleShape, color = palette.statusWait.copy(alpha = 0.14f)) {
                    Text(
                        text = "待联机投递 ${uiState.offlineOutboxCount}",
                        style = dotBodyStyle(size = 11.sp, color = palette.statusWait, weight = FontWeight.Medium),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (snap.deviceName.isNotBlank() && uiState.savedConnection != null) {
                Text(
                    text = snap.deviceName,
                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Warm Editorial Greeting
        val lead = snap.greetingTitle.ifBlank {
            if (uiState.routeKind == DotRouteKind.SOLO) "先在手机上轻装记事，" else "今天为你盯紧了，"
        }
        val segments = buildList {
            if (unreadOutreach.isNotEmpty()) {
                add(DotInlineDotsSegment("ai-inline", 1, "${unreadOutreach.size} 条参谋新报"))
            }
            if (snap.counts.wait > 0) {
                add(DotInlineDotsSegment("wait", snap.counts.wait, "${snap.counts.wait} 件等你拍板"))
            }
            if (snap.counts.run > 0) {
                add(DotInlineDotsSegment("run", snap.counts.run, "${snap.counts.run} 件推进中"))
            }
        }
        DotInlineStatusGreeting(
            leadMuted = lead,
            segments = segments,
            emptyMainLine = snap.rhythmBanner.ifBlank { "今天清净，有要托付的随时叫我。" },
            palette = palette
        )

        // Cross-Host Standby Approval Alert
        uiState.standbyApprovalAlert?.let { standby ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardFront)
                    .border(BorderStroke(1.dp, palette.statusWait.copy(alpha = 0.35f)), RoundedCornerShape(12.dp))
                    .clickable { scope.launch { store.switchActiveHost(standby.hostId) } }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DotPulseIndicator(state = "wait", size = 6.5.dp, palette = palette)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "「${standby.deviceName}」有 ${standby.pendingApprovalCount} 条待准奏",
                        style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                    )
                    Text(
                        text = "后台同时在线守候中 · 轻点一键切过去处理",
                        style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                    )
                }
                Text(
                    text = "切换 ›",
                    style = dotBodyStyle(size = 12.sp, color = palette.statusWait, weight = FontWeight.Medium)
                )
            }
        }

        // Pending Desktop Approvals / Questions
        if (snap.pendingInputs.isNotEmpty()) {
            DesktopPendingInputSection(
                store = store,
                inputs = snap.pendingInputs,
                palette = palette,
                showOpenSessionLink = true
            )
        }

        // 3D Cylinder Focus Carousel or Quiet Xuan Card
        if (carouselCards.isNotEmpty()) {
            DotCylinderCarousel(
                items = carouselCards,
                palette = palette,
                onOpenCard = { card ->
                    if (card.isMicroCard) {
                        store.openMicroCardFromDossier(card)
                    } else if (card.isProactiveOutreach) {
                        val msgId = card.proactiveOutreachMessageId
                        if (msgId != null) {
                            store.openProactiveOutreach(msgId, focusKeyboard = false)
                        } else {
                            store.openChatDrawer(focusKeyboard = false)
                        }
                    } else if (card.realMarkdown != null) {
                        store.openReaderDossier(card)
                    } else {
                        store.openNavigationDossier(card)
                    }
                },
                onPrimaryCardAction = { card ->
                    when {
                        card.isMicroCard -> card.microCard?.let { store.refreshMicroCard(it, live = true) }
                        card.isProactiveOutreach -> {
                            val msgId = card.proactiveOutreachMessageId
                            if (msgId != null) {
                                store.openProactiveOutreach(msgId, focusKeyboard = true)
                            } else {
                                store.openChatDrawer(focusKeyboard = true)
                            }
                        }
                        card.isUnreviewedPrebake -> store.adoptPrebakeDossier(card)
                        else -> store.completeDossier(card)
                    }
                },
                onDismissProactiveCard = { card ->
                    if (card.isProactiveOutreach) {
                        card.proactiveOutreachMessageId?.let { store.markProactiveMessageRead(it) }
                    } else if (card.isUnreviewedPrebake) {
                        store.dismissPrebakeDossier(card)
                    }
                }
            )
        } else {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.card,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DotPulseIndicator(state = "done", size = 6.dp, palette = palette)
                        Text("此刻清朗", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.Medium))
                    }
                    Text(
                        text = "手头几件事都妥了，有想托付的直接点下方输入栏。",
                        style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary)
                    )
                }
            }
        }

        // Unified Schedule & Reminders 5-Column Timeline
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DotSectionHeader(
                title = "今日日程与随手办",
                palette = palette,
                trailing = if (regularSchedule.isEmpty() && snap.reminders.isEmpty()) null else "${regularSchedule.size + snap.reminders.count { !it.done }}",
                actionLabel = if (uiState.phonePermissions.calendarReadGranted) "刷新日历" else "接入日历",
                onAction = {
                    val readOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                        PackageManager.PERMISSION_GRANTED
                    val writeOk = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                        PackageManager.PERMISSION_GRANTED
                    if (readOk && writeOk) {
                        scope.launch { store.authorizeAndSyncCalendar() }
                    } else {
                        calendarPermissionLauncher.launch(
                            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                        )
                    }
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                if (regularSchedule.isEmpty() && snap.reminders.isEmpty()) {
                    Text(
                        text = "今日日程清净，可点下方记一条随手办或接入系统日历。",
                        style = dotBodyStyle(size = 12.5.sp, color = palette.inkTertiary),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    regularSchedule.forEachIndexed { idx, item ->
                        ScheduleTimelineRow(
                            item = item,
                            palette = palette,
                            onTap = {
                                val prompt = item.actionPrompt?.takeIf { it.isNotBlank() }
                                    ?: "帮我看一下「${item.title}」（${item.timeLabel}）需要准备什么"
                                store.openLightweightAction(prompt = prompt, scheduleItemId = item.id)
                            }
                        )
                        if (idx < regularSchedule.lastIndex || snap.reminders.isNotEmpty()) {
                            HorizontalDivider(color = palette.hairline)
                        }
                    }

                    snap.reminders.forEachIndexed { idx, rem ->
                        ReminderTimelineRow(
                            item = rem,
                            palette = palette,
                            onToggle = { store.toggleReminder(rem) },
                            onTap = {
                                val prompt = rem.actionPrompt?.takeIf { it.isNotBlank() }
                                if (prompt != null) {
                                    store.openLightweightAction(prompt = prompt)
                                } else {
                                    store.toggleReminder(rem)
                                }
                            }
                        )
                        if (idx < snap.reminders.lastIndex) {
                            HorizontalDivider(color = palette.hairline)
                        }
                    }
                }
            }

            // Collapsible Birthday Fold
            if (birthdayItems.isNotEmpty()) {
                val namesPreview = birthdayItems.flatMap { it.groupedNames ?: listOf(it.title) }.distinct()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.subtleFill)
                        .clickable { showBirthdayFold = !showBirthdayFold }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DotScheduleCategoryIcon(iconKey = "birthday", tint = palette.inkSecondary, size = 12.dp)
                        Text(
                            text = "今日生日与纪念日 · ${namesPreview.size} 项",
                            style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
                            modifier = Modifier.weight(1f)
                        )
                        if (showBirthdayFold) {
                            DotIconChevronDown(tint = palette.inkTertiary, size = 13.dp)
                        } else {
                            DotIconChevronRight(tint = palette.inkTertiary, size = 13.dp)
                        }
                    }
                    AnimatedVisibility(visible = showBirthdayFold) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            birthdayItems.forEach { b ->
                                Text(
                                    text = "${b.title}${if (b.subtitle.isNotBlank()) " · ${b.subtitle}" else ""}",
                                    style = dotBodyStyle(size = 12.sp, color = palette.inkPrimary),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            val prompt = b.actionPrompt?.takeIf { it.isNotBlank() }
                                                ?: "今天是「${b.title}」，帮我拟一句得体的问候"
                                            store.openLightweightAction(prompt, scheduleItemId = b.id)
                                        }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // + 记一条 inline reminder adder
            if (showAddReminder) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardFront)
                        .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    BasicTextField(
                        value = newReminderText,
                        onValueChange = { newReminderText = it },
                        singleLine = true,
                        cursorBrush = SolidColor(palette.inkPrimary),
                        textStyle = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (newReminderText.isEmpty()) {
                                Text("顺手记一条待办或提醒…", style = dotBodyStyle(size = 13.sp, color = palette.inkGhost))
                            }
                            inner()
                        }
                    )
                    DotPrimaryCapsule(
                        title = "记下",
                        enabled = newReminderText.trim().isNotEmpty(),
                        palette = palette,
                        onClick = {
                            val txt = newReminderText.trim()
                            newReminderText = ""
                            showAddReminder = false
                            scope.launch { store.quickAddReminder(txt) }
                        }
                    )
                    DotLinkButton(
                        title = "取消",
                        palette = palette,
                        color = palette.inkTertiary,
                        onClick = {
                            showAddReminder = false
                            newReminderText = ""
                        }
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showAddReminder = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    DotIconPlus(tint = palette.inkSecondary, size = 12.dp)
                    Text("记一条", style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, weight = FontWeight.Medium))
                }
            }
        }
    }
}

/**
 * 5-column aligned timeline row: `42.dp | 18.dp | 1fr | auto | 26.dp`.
 */
@Composable
private fun ScheduleTimelineRow(
    item: DotScheduleItem,
    palette: DotPalette,
    onTap: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = item.timeLabel.ifBlank { "全天" },
            style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
            maxLines = 1,
            modifier = Modifier.width(42.dp)
        )
        Box(modifier = Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            DotScheduleCategoryIcon(
                iconKey = item.iconCategory ?: "work",
                tint = palette.inkTertiary,
                size = 12.dp
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = item.title,
                style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                item.subtitle.takeIf { it.isNotBlank() },
                item.sourceLabel?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!item.statusBadge.isNullOrBlank()) {
            Surface(shape = CircleShape, color = palette.subtleFill) {
                Text(
                    text = item.statusBadge,
                    style = dotBodyStyle(size = 10.5.sp, color = palette.inkSecondary),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
        Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.CenterEnd) {
            DotTrailingChevron(palette = palette)
        }
    }
}

@Composable
private fun ReminderTimelineRow(
    item: DotReminderItem,
    palette: DotPalette,
    onToggle: () -> Unit,
    onTap: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = item.timeLabel.ifBlank { "随时" },
            style = dotBodyStyle(
                size = 12.sp,
                color = if (item.overdue == true && !item.done) palette.statusOverdue else palette.inkTertiary
            ),
            maxLines = 1,
            modifier = Modifier.width(42.dp)
        )
        Box(modifier = Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            DotScheduleCategoryIcon(
                iconKey = item.iconCategory ?: "note",
                tint = palette.inkTertiary,
                size = 12.dp
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = item.text,
                style = dotBodyStyle(
                    size = 13.5.sp,
                    color = if (item.done) palette.inkTertiary else palette.inkPrimary
                ).copy(textDecoration = if (item.done) TextDecoration.LineThrough else null),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (item.sourceLabel.isNotBlank()) {
                Text(
                    text = item.sourceLabel,
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary),
                    maxLines = 1
                )
            }
        }
        Box(
            modifier = Modifier
                .width(26.dp)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.CenterEnd
        ) {
            Surface(
                onClick = onToggle,
                shape = CircleShape,
                color = if (item.done) palette.statusDone.copy(alpha = 0.16f) else palette.card,
                border = BorderStroke(1.dp, if (item.done) palette.statusDone else palette.borderStrong),
                modifier = Modifier.size(20.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (item.done) {
                        DotIconCheck(tint = palette.statusDone, size = 11.dp)
                    }
                }
            }
        }
    }
}
