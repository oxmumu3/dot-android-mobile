package ai.finvo.dot.mobile.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ai.finvo.dot.mobile.core.DotOutgoingAttachment
import ai.finvo.dot.mobile.core.DotRouteKind
import ai.finvo.dot.mobile.core.DotStoreViewModel
import ai.finvo.dot.mobile.core.DotUnreadElevator
import ai.finvo.dot.mobile.system.DotImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AUTO_READ_DWELL_MS = 1200L

@Composable
fun MuseChatDrawerSheet(
    store: DotStoreViewModel,
    palette: DotPalette,
    onDismiss: () -> Unit
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var draftText by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<DotOutgoingAttachment>>(emptyList()) }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current

    val initialTargetId = remember { uiState.chatEntry?.targetMessageId ?: uiState.activeReplyToMessageId }
    var didInitialScroll by remember { mutableStateOf(false) }
    var followBottom by remember { mutableStateOf(initialTargetId == null) }
    var listViewportHeightPx by remember { mutableStateOf(0) }
    var lastJumpedUnreadId by remember { mutableStateOf<String?>(initialTargetId) }
    var highlightedUnreadId by remember { mutableStateOf<String?>(initialTargetId) }
    var sessionAutoReadIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val unreadMessages = remember(snap.messages) { store.unreadProactiveMessages(snap) }
    val topObstructionPx = with(density) {
        if (unreadMessages.isNotEmpty()) 48.dp.toPx().toDouble() else 0.0
    }

    val visibleUnreadIds by remember(unreadMessages, listViewportHeightPx, topObstructionPx) {
        derivedStateOf {
            if (listViewportHeightPx <= 0 || unreadMessages.isEmpty()) {
                emptySet()
            } else {
                val unreadSet = unreadMessages.mapTo(HashSet()) { it.id }
                listState.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                    val keyStr = item.key as? String ?: return@mapNotNull null
                    if (keyStr !in unreadSet) return@mapNotNull null
                    if (DotUnreadElevator.isCardVisibleInViewport(
                            minY = item.offset.toDouble(),
                            maxY = (item.offset + item.size).toDouble(),
                            viewportHeight = listViewportHeightPx.toDouble(),
                            topObstruction = topObstructionPx
                        )
                    ) {
                        keyStr
                    } else {
                        null
                    }
                }.toSet()
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                draftText = if (draftText.isBlank()) spoken else "$draftText $spoken"
            }
        }
    }

    fun startDictation() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出你要交代给 Dot 的事")
        }
        runCatching { speechLauncher.launch(intent) }.onFailure {
            store.showStatusHint("当前设备未启用系统语音输入，请直接打字")
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val att = withContext(Dispatchers.IO) { DotImageCompressor.compressFromUri(context, uri) }
                if (att != null) {
                    pendingAttachments = (pendingAttachments + att).take(3)
                } else {
                    store.showStatusHint("读取图片失败")
                }
            }
        }
    }

    LaunchedEffect(uiState.chatEntry) {
        val prefill = uiState.chatEntry?.prefill?.trim().orEmpty()
        if (prefill.isNotEmpty() && draftText.isBlank()) {
            draftText = prefill
        }
    }

    LaunchedEffect(uiState.chatAutoFocus, uiState.chatAutoStartDictation) {
        if (uiState.chatAutoStartDictation) {
            startDictation()
        } else if (uiState.chatAutoFocus) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(highlightedUnreadId) {
        val target = highlightedUnreadId ?: return@LaunchedEffect
        delay(AUTO_READ_DWELL_MS)
        if (highlightedUnreadId == target) {
            highlightedUnreadId = null
        }
    }

    val effectiveLive = remember(uiState.liveStreamState, snap.activeChatRun) {
        store.effectiveMainLiveStream(uiState)
    }
    val mainRunning = uiState.isSendingCommand || effectiveLive != null || snap.advisorActivity?.kind == "chat"
    val mainStatusLabel = remember(uiState.liveStreamState, uiState.isSendingCommand, snap.activeChatRun, snap.advisorActivity) {
        store.effectiveMainStatusLabel(uiState)
    }

    LaunchedEffect(snap.messages.size, effectiveLive?.text, effectiveLive?.toolSteps?.size, mainRunning) {
        if (!didInitialScroll && snap.messages.isNotEmpty()) {
            didInitialScroll = true
            if (initialTargetId != null) {
                val idx = snap.messages.indexOfFirst { it.id == initialTargetId }
                if (idx >= 0) {
                    followBottom = (idx == snap.messages.lastIndex)
                    lastJumpedUnreadId = initialTargetId
                    highlightedUnreadId = initialTargetId
                    val offsetPx = if (idx == snap.messages.lastIndex) 0 else -topObstructionPx.toInt()
                    listState.scrollToItem(idx, scrollOffset = offsetPx)
                    return@LaunchedEffect
                }
            }
        }
        val total = snap.messages.size + if (effectiveLive != null || mainRunning) 1 else 0
        if (total > 0 && followBottom) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DotClearDialogDim()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Sheet Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DotPulseIndicator(
                        state = if (mainRunning) "run" else "ai-inline",
                        size = 6.dp,
                        palette = palette
                    )
                    Text(
                        text = if (mainRunning) "参谋正在回应…" else "参谋主对话",
                        style = dotEditorialTextStyle(size = 18.sp, color = palette.inkPrimary),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = palette.subtleFill,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DotIconClose(tint = palette.inkPrimary, size = 14.dp)
                        }
                    }
                }

                val standaloneCfg = uiState.standaloneConfig
                val routeNote = when {
                    standaloneCfg.isReady && standaloneCfg.preferStandaloneMode ->
                        "手机独立模式 · ${standaloneCfg.modeAndEffortSummary}"
                    uiState.routeKind == DotRouteKind.LAN || uiState.routeKind == DotRouteKind.REMOTE ->
                        "已连 ${snap.deviceName} · ${uiState.routeKind.label} · 对话直派"
                    uiState.routeKind == DotRouteKind.OFFLINE_QUEUE && standaloneCfg.isReady && standaloneCfg.useWhenMacOffline ->
                        "电脑离线 · 手机独立接棒（${standaloneCfg.modeAndEffortSummary}）"
                    uiState.routeKind == DotRouteKind.OFFLINE_QUEUE ->
                        "离线暂存 · 说完的交代连上电脑立即执行"
                    standaloneCfg.isReady ->
                        "手机独立模式（${standaloneCfg.modeAndEffortSummary}）"
                    else ->
                        "本机随手记事"
                }
                val routeDotState = when {
                    standaloneCfg.isReady && (standaloneCfg.preferStandaloneMode || uiState.routeKind == DotRouteKind.SOLO) -> "done"
                    uiState.routeKind == DotRouteKind.OFFLINE_QUEUE ->
                        if (standaloneCfg.isReady && standaloneCfg.useWhenMacOffline) "done" else "wait"
                    uiState.routeKind == DotRouteKind.SOLO -> "quiet"
                    else -> "done"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DotPulseIndicator(state = routeDotState, size = 5.5.dp, palette = palette)
                    Text(
                        text = routeNote,
                        style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.savedConnection != null && standaloneCfg.isReady) {
                        if (standaloneCfg.preferStandaloneMode) {
                            DotPrimaryCapsule(
                                title = "切回电脑",
                                palette = palette,
                                onClick = { store.setPreferStandaloneMode(false) }
                            )
                        } else {
                            DotSecondaryCapsule(
                                title = "切手机独立",
                                palette = palette,
                                onClick = { store.setPreferStandaloneMode(true) }
                            )
                        }
                    }
                }

                val entry = uiState.chatEntry
                if (entry != null && !entry.title.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.proactiveSurface,
                        border = BorderStroke(1.dp, palette.proactiveBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = entry.title,
                                style = dotBodyStyle(size = 12.sp, color = palette.proactiveInk, weight = FontWeight.SemiBold)
                            )
                            if (!entry.detail.isNullOrBlank()) {
                                Text(
                                    text = entry.detail,
                                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.hairline)

            uiState.snapshot.backgroundHealthBanner?.let { bgBanner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleFill)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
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
                        Text(
                            text = bgBanner.summary,
                            style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                        )
                        Text(
                            text = bgBanner.hint,
                            style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary)
                        )
                    }
                    Text(
                        text = "忽略",
                        style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium),
                        modifier = Modifier
                            .clickable { store.dismissBackgroundFailureBanner() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
                HorizontalDivider(color = palette.hairline)
            }

            // Message List + Top-Right Floating Unread Elevator Overlay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { listViewportHeightPx = it.height }
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(snap.messages, key = { it.id }) { msg ->
                        val isProactive = msg.isProactiveCard
                        val isUnread = isProactive && msg.unread == true
                        val isVisibleInViewport = isUnread && (msg.id in visibleUnreadIds)
                        val isHighlighted = (highlightedUnreadId == msg.id)

                        if (isProactive) {
                            LaunchedEffect(msg.id, isVisibleInViewport) {
                                if (isVisibleInViewport) {
                                    delay(AUTO_READ_DWELL_MS)
                                    sessionAutoReadIds = sessionAutoReadIds + msg.id
                                    store.markProactiveMessageRead(msg.id)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.cardFront,
                                border = BorderStroke(
                                    width = if (isHighlighted) 1.6.dp else 1.dp,
                                    color = if (isHighlighted) palette.proactiveInk else palette.proactiveBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        DotPulseIndicator(
                                            state = if (isUnread) "ai-focus" else "done",
                                            size = 6.dp,
                                            palette = palette
                                        )
                                        Text(
                                            text = msg.proactiveTitle?.takeIf { it.isNotBlank() } ?: "参谋新报",
                                            style = dotEditorialTextStyle(size = 14.5.sp, color = palette.proactiveInk),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isUnread) {
                                            Surface(
                                                onClick = {
                                                    sessionAutoReadIds = sessionAutoReadIds + msg.id
                                                    store.markProactiveMessageRead(msg.id)
                                                },
                                                shape = CircleShape,
                                                color = palette.proactiveHalo
                                            ) {
                                                Text(
                                                    text = "未读",
                                                    style = dotBodyStyle(
                                                        size = 10.5.sp,
                                                        color = palette.proactiveInk,
                                                        weight = FontWeight.Medium
                                                    ),
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }

                                    DotConversationMessageRow(
                                        message = msg,
                                        dossierId = null,
                                        store = store,
                                        palette = palette
                                    )

                                    if (!msg.quickReplies.isNullOrEmpty() &&
                                        (isUnread || msg.id == uiState.activeReplyToMessageId || msg.id in sessionAutoReadIds)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                        ) {
                                            msg.quickReplies.forEach { reply ->
                                                DotSecondaryCapsule(
                                                    title = reply,
                                                    palette = palette,
                                                    onClick = {
                                                        followBottom = true
                                                        store.submitCommand(
                                                            rawText = reply,
                                                            source = "proactive_reply",
                                                            replyToMessageId = msg.id
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            DotConversationMessageRow(
                                message = msg,
                                dossierId = null,
                                store = store,
                                palette = palette
                            )
                        }
                    }

                    if (effectiveLive != null) {
                        item(key = "live-main-stream") {
                            DotStreamingMessageRow(
                                live = effectiveLive,
                                dossierId = null,
                                store = store,
                                palette = palette,
                                fallbackLabel = mainStatusLabel
                            )
                        }
                    } else if (mainRunning) {
                        item(key = "live-main-thinking") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                DotPulseIndicator(state = "run", size = 6.dp, palette = palette)
                                Text(
                                    text = mainStatusLabel,
                                    style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary)
                                )
                            }
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = unreadMessages.isNotEmpty(),
                    enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
                    exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 16.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.proactiveBorder),
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.height(30.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "↑ ${unreadMessages.size} 条未读",
                                style = dotBodyStyle(
                                    size = 11.5.sp,
                                    color = palette.proactiveInk,
                                    weight = FontWeight.Medium
                                ),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clickable {
                                        val nextId = DotUnreadElevator.nextTargetId(
                                            unreadIds = unreadMessages.map { it.id },
                                            allMessageIds = snap.messages.map { it.id },
                                            currentTargetId = lastJumpedUnreadId
                                        ) ?: return@clickable
                                        val targetIdx = snap.messages.indexOfFirst { it.id == nextId }
                                        if (targetIdx >= 0) {
                                            lastJumpedUnreadId = nextId
                                            highlightedUnreadId = nextId
                                            followBottom = (targetIdx == snap.messages.lastIndex)
                                            val offsetPx = if (targetIdx == snap.messages.lastIndex) 0 else -topObstructionPx.toInt()
                                            scope.launch {
                                                listState.animateScrollToItem(targetIdx, scrollOffset = offsetPx)
                                            }
                                        }
                                    }
                                    .padding(start = 11.dp, end = 9.dp, top = 5.dp, bottom = 5.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(13.dp)
                                    .background(palette.hairline)
                            )
                            Text(
                                text = "全部已读",
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clickable {
                                        sessionAutoReadIds = sessionAutoReadIds + unreadMessages.map { it.id }
                                        highlightedUnreadId = null
                                        store.markAllProactiveRead()
                                    }
                                    .padding(start = 9.dp, end = 11.dp, top = 5.dp, bottom = 5.dp)
                            )
                        }
                    }
                }
            }

            // Suggested Prompts & Reply Chips
            val quickPills = (uiState.chatEntry?.replies.orEmpty() + snap.suggestedPrompts).distinct().take(4)
            if (quickPills.isNotEmpty() && !uiState.isSendingCommand) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    quickPills.forEach { pill ->
                        Surface(
                            onClick = {
                                followBottom = true
                                store.submitCommand(
                                    rawText = pill,
                                    source = uiState.chatEntry?.source ?: "chip",
                                    scheduleItemId = uiState.chatEntry?.scheduleItemId,
                                    replyToMessageId = uiState.activeReplyToMessageId
                                )
                            },
                            shape = CircleShape,
                            color = palette.card,
                            border = BorderStroke(1.dp, palette.hairline)
                        ) {
                            Text(
                                text = pill,
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary),
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.hairline)

            // Bottom Composer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (uiState.stagedLocalDocument != null) {
                    val doc = uiState.stagedLocalDocument!!
                    Surface(
                        onClick = { store.stageLocalDocument(null) },
                        shape = CircleShape,
                        color = palette.subtleFill
                    ) {
                        Text(
                            text = "文档：${doc.fileName} ×",
                            style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                if (pendingAttachments.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pendingAttachments.forEachIndexed { idx, att ->
                            Surface(
                                onClick = {
                                    pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != idx }
                                },
                                shape = CircleShape,
                                color = palette.subtleFill
                            ) {
                                Text(
                                    text = "图片 #${idx + 1} (${att.width ?: 0}x${att.height ?: 0}) ×",
                                    style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            pickPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = CircleShape,
                        color = palette.subtleFill,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DotIconPhoto(tint = palette.inkSecondary, size = 16.dp)
                        }
                    }

                    Surface(
                        onClick = { startDictation() },
                        shape = CircleShape,
                        color = palette.subtleFill,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DotIconMic(tint = palette.inkSecondary, size = 16.dp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(palette.cardFront)
                            .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(20.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            cursorBrush = SolidColor(palette.inkPrimary),
                            textStyle = dotBodyStyle(size = 14.sp, color = palette.inkPrimary),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                            decorationBox = { inner ->
                                if (draftText.isEmpty()) {
                                    Text("记下、提问或直接托付…", style = dotBodyStyle(size = 13.5.sp, color = palette.inkGhost))
                                }
                                inner()
                            }
                        )
                    }

                    val pickDocLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) {
                            runCatching {
                                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                if (bytes != null && bytes.size <= 25 * 1024 * 1024) {
                                    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                                    val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "document" } ?: "document"
                                    store.stageLocalDocument(
                                        ai.finvo.dot.mobile.core.DotStagedLocalDocument(
                                            fileName = name,
                                            mimeType = mime,
                                            bytes = bytes
                                        )
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            pickDocLauncher.launch(arrayOf("application/pdf", "text/*", "application/json", "*/*"))
                        },
                        shape = CircleShape,
                        color = palette.subtleFill,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("文", style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium))
                        }
                    }

                    val canSend = (draftText.trim().isNotEmpty() || pendingAttachments.isNotEmpty() || uiState.stagedLocalDocument != null) && !uiState.isSendingCommand
                    Surface(
                        onClick = {
                            if (!canSend) return@Surface
                            val text = draftText.trim()
                            val atts = pendingAttachments
                            val entry = uiState.chatEntry
                            followBottom = true
                            draftText = ""
                            pendingAttachments = emptyList()
                            store.submitCommand(
                                rawText = text,
                                source = entry?.source ?: "drawer",
                                scheduleItemId = entry?.scheduleItemId,
                                attachments = atts,
                                replyToMessageId = uiState.activeReplyToMessageId
                            )
                            store.clearChatEntry()
                        },
                        enabled = canSend,
                        shape = CircleShape,
                        color = if (canSend) palette.capsuleBg else palette.subtleFill,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DotIconSend(
                                tint = if (canSend) palette.capsuleText else palette.inkTertiary,
                                size = 15.dp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DotGlobalConsentAndTierCDialogs(
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val uiState by store.uiState.collectAsState()

    val consentCmd = uiState.pendingConsentCommand
    if (consentCmd != null) {
        Dialog(onDismissRequest = { store.savePendingCommandLocallyWithoutSending() }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardFront,
                border = BorderStroke(1.dp, palette.borderStrong)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "发送到电脑端执行？",
                        style = dotEditorialTextStyle(size = 19.sp, color = palette.inkPrimary)
                    )
                    Text(
                        text = "这条消息会通过你自有的加密通道送达已配对的电脑工作台（不会上传到任何第三方公有云）。若只想自己先记下，可选择「仅存本机」。",
                        style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                        DotPrimaryCapsule(
                            title = "同意并发送",
                            palette = palette,
                            onClick = { store.confirmAIConsentAndSend() }
                        )
                        DotSecondaryCapsule(
                            title = "仅存本机",
                            palette = palette,
                            onClick = { store.savePendingCommandLocallyWithoutSending() }
                        )
                    }
                }
            }
        }
    }

    val tierC = uiState.activeTierCProposal
    if (tierC != null) {
        Dialog(onDismissRequest = { store.dismissTierCProposal() }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardFront,
                border = BorderStroke(1.2.dp, palette.proactiveBorder)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DotPulseIndicator(state = "ai-inline", size = 6.dp, palette = palette)
                        Text("建议立项深办", style = dotBodyStyle(size = 12.sp, color = palette.proactiveInk, weight = FontWeight.SemiBold))
                    }
                    Text(
                        text = tierC.topicTitle.ifBlank { "交由电脑深办" },
                        style = dotEditorialTextStyle(size = 18.5.sp, color = palette.inkPrimary)
                    )
                    if (tierC.prompt.isNotBlank()) {
                        Text(
                            text = tierC.prompt,
                            style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                        DotPrimaryCapsule(
                            title = "确认交办",
                            palette = palette,
                            onClick = {
                                val raw = tierC.originalText
                                store.dismissTierCProposal()
                                store.submitCommand(rawText = raw, source = "tier_c", confirmTierC = "yes")
                            }
                        )
                        DotSecondaryCapsule(
                            title = "先不用",
                            palette = palette,
                            onClick = { store.dismissTierCProposal() }
                        )
                    }
                }
            }
        }
    }
}
