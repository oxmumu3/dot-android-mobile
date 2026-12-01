package ai.finvo.dot.mobile.ui

import android.graphics.Matrix
import android.graphics.SweepGradient as AndroidSweepGradient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.finvo.dot.mobile.core.DotMainTab
import ai.finvo.dot.mobile.core.DotStoreViewModel

@Composable
fun RootShellScreen(
    store: DotStoreViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val palette = rememberDotPalette(uiState.appearance)

    if (!uiState.hasCompletedOnboarding) {
        OnboardingScreen(
            store = store,
            palette = palette,
            modifier = modifier
        )
        return
    }

    val snap = uiState.snapshot
    val unreadMessages = remember(snap.messages) { store.unreadProactiveMessages(snap) }
    val unreadCards = remember(unreadMessages) { store.unreadCardProactiveMessages(snap) }
    val unreadWhispers = remember(unreadMessages) { store.unreadWhisperProactiveMessages(snap) }
    val workingText = remember(uiState.liveStreamState, uiState.isSendingCommand, snap.advisorActivity, snap.activeChatRun) {
        store.activeAdvisorStatusText(uiState)
    }
    val activeDossierCount = remember(snap.dossiers) { store.activeDossiers(snap).size }
    val insight = snap.liveInsight
    val eligibleLiveInsight = remember(insight) {
        insight?.takeIf {
            it.unread &&
                !it.id.startsWith("ins-google-") &&
                !it.id.startsWith("ins-pro-") &&
                !it.id.startsWith("ins-msg-") &&
                it.sourceRef != "chief" &&
                it.sourceRef != "chief_whisper"
        }
    }

    var quickInput by remember { mutableStateOf("") }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
    ) {
        when (uiState.selectedTab) {
            DotMainTab.TODAY -> TodayScreen(store = store, palette = palette)
            DotMainTab.DOSSIERS -> DossiersScreen(store = store, palette = palette)
            DotMainTab.MEMORY -> MemoryPortraitScreen(store = store, palette = palette)
            DotMainTab.CONNECT -> ConnectSettingsScreen(store = store, palette = palette)
        }

        // Bottom Floating Chrome (Undo + Hint + Morphing Capsule + Solid Canvas 48dp 4-tab Bar)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                palette.canvas.copy(alpha = 0f),
                                palette.canvas
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            DotOperationFeedbackBanner(hint = uiState.statusHint, palette = palette)

            AnimatedVisibility(
                visible = uiState.undoBanner != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(160))
            ) {
                uiState.undoBanner?.let { undo ->
                    Surface(
                        shape = CircleShape,
                        color = palette.capsuleBg,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(undo.message, style = dotBodyStyle(size = 12.5.sp, color = palette.capsuleText))
                            Text(
                                text = "撤回",
                                style = dotBodyStyle(size = 12.5.sp, color = Color(0xFFD99B52), weight = FontWeight.SemiBold),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { store.triggerUndo() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Orthogonal 4-State Bottom Bar matching iOS RootShellView:
            // 1. working (activeAdvisorStatusText != null)
            // 2. whisperMessage / eligibleLiveInsight (only when unreadCards is empty)
            // 3. command (unreadMessages.isNotEmpty() -> calm capsule + N 条未读)
            // 4. command (quiet -> input pill)
            val whisperMsg = if (unreadCards.isEmpty()) unreadWhispers.lastOrNull() else null
            val trayInsight = if (unreadCards.isEmpty() && whisperMsg == null) eligibleLiveInsight else null

            when {
                workingText != null -> {
                    WorkingStatusCapsule(
                        text = workingText,
                        palette = palette,
                        onOpen = { store.openChatDrawer(focusKeyboard = false) }
                    )
                }
                whisperMsg != null -> {
                    val rawTitle = whisperMsg.proactiveTitle?.trim().orEmpty()
                    val preview = ai.finvo.dot.mobile.core.DotChatMarkdownParser.proactiveCardPreview(whisperMsg.text, maxLines = 1)
                    ProactiveMorphingCapsule(
                        title = preview.ifBlank { "点开查看并快速回应" },
                        subtitle = rawTitle.ifBlank { "参谋轻提醒" },
                        palette = palette,
                        onOpen = { store.openProactiveOutreach(whisperMsg.id, focusKeyboard = true) },
                        onDismiss = { store.markProactiveMessageRead(whisperMsg.id) }
                    )
                }
                trayInsight != null -> {
                    ProactiveMorphingCapsule(
                        title = trayInsight.eyebrow.ifBlank { trayInsight.prompt.orEmpty() }.ifBlank { "参谋轻提醒" },
                        subtitle = trayInsight.title.ifBlank { "参谋轻提醒" },
                        palette = palette,
                        onOpen = { store.openLiveInsightInChat() },
                        onDismiss = { store.dismissLiveInsight() }
                    )
                }
                unreadMessages.isNotEmpty() -> {
                    UnreadCommandCapsule(
                        unreadCount = unreadMessages.size,
                        palette = palette,
                        onOpenLatestUnread = {
                            unreadMessages.lastOrNull()?.let { latest ->
                                store.openProactiveOutreach(latest.id, focusKeyboard = false)
                            } ?: store.openChatDrawer(focusKeyboard = false)
                        }
                    )
                }
                else -> {
                    QuietCommandCapsule(
                        text = quickInput,
                        onTextChange = { quickInput = it },
                        isSending = uiState.isSendingCommand,
                        palette = palette,
                        onOpenDrawer = { store.openChatDrawer(focusKeyboard = false) },
                        onDictate = { store.openChatDrawer(focusKeyboard = false, startDictation = true) },
                        onSend = {
                            val txt = quickInput.trim()
                            if (txt.isNotEmpty()) {
                                quickInput = ""
                                store.submitCommand(rawText = txt, source = "capsule")
                            } else {
                                store.openChatDrawer(focusKeyboard = true)
                            }
                        }
                    )
                }
            }

            // 48dp Bottom Tab Bar with 4.5dp active ink dot
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DotMainTab.entries.forEach { tab ->
                    val selected = uiState.selectedTab == tab
                    val labelTitle = if (tab == DotMainTab.DOSSIERS && activeDossierCount > 0) {
                        "在办 $activeDossierCount"
                    } else {
                        tab.title
                    }
                    val showDotBadge = tab == DotMainTab.DOSSIERS && snap.pendingInputs.isNotEmpty()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { store.setSelectedTab(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = labelTitle,
                                style = dotBodyStyle(
                                    size = 13.sp,
                                    color = if (selected) palette.inkPrimary else palette.tabInactive,
                                    weight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            )
                            if (showDotBadge) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(palette.statusWait)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .size(4.5.dp)
                                .clip(CircleShape)
                                .background(if (selected) palette.inkPrimary else Color.Transparent)
                        )
                    }
                }
            }
            }
        }
    }

    uiState.navigationDossier?.let { navDossier ->
        SessionDetailDialog(
            dossier = navDossier,
            store = store,
            palette = palette,
            onDismiss = { store.openNavigationDossier(null) }
        )
    }

    uiState.readerDossier?.let { readerDossier ->
        DeliverableReaderDialog(
            dossier = readerDossier,
            store = store,
            palette = palette,
            onDismiss = { store.openReaderDossier(null) }
        )
    }

    uiState.readerOutputItem?.let { readerOutput ->
        OutputReaderDialog(
            item = readerOutput,
            store = store,
            palette = palette,
            onDismiss = { store.closeOutputReader() }
        )
    }

    uiState.selectedMicroCard?.let { selectedCard ->
        DotMicroCardDetailDialog(
            card = selectedCard,
            store = store,
            palette = palette,
            onDismiss = { store.closeMicroCard() }
        )
    }

    if (uiState.showChatDrawer) {
        MuseChatDrawerSheet(
            store = store,
            palette = palette,
            onDismiss = { store.closeChatDrawer() }
        )
    }

    DotGlobalConsentAndTierCDialogs(store = store, palette = palette)
}

@Composable
private fun WorkingStatusCapsule(
    text: String,
    palette: DotPalette,
    onOpen: () -> Unit
) {
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = palette.card,
        border = BorderStroke(1.dp, palette.borderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DotPulseIndicator(state = "run", size = 6.5.dp, palette = palette)
            Text(
                text = text,
                style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = palette.statusRun.copy(alpha = if (palette.isDark) 0.20f else 0.12f)
            ) {
                Text(
                    text = "进行中 ›",
                    style = dotBodyStyle(size = 11.sp, color = palette.statusRun, weight = FontWeight.Medium),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun UnreadCommandCapsule(
    unreadCount: Int,
    palette: DotPalette,
    onOpenLatestUnread: () -> Unit
) {
    Surface(
        onClick = onOpenLatestUnread,
        shape = CircleShape,
        color = palette.card,
        border = BorderStroke(1.dp, palette.borderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "随口说：记提醒、排日程、问进展…",
                style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = palette.proactiveHalo
            ) {
                Text(
                    text = "$unreadCount 条未读",
                    style = dotBodyStyle(size = 11.sp, color = palette.proactiveInk, weight = FontWeight.Medium),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun QuietCommandCapsule(
    text: String,
    onTextChange: (String) -> Unit,
    isSending: Boolean,
    palette: DotPalette,
    onOpenDrawer: () -> Unit,
    onDictate: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = palette.cardFront,
        border = BorderStroke(1.dp, palette.borderStrong),
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenDrawer)
                    .semantics { contentDescription = "打开参谋主对话" },
                contentAlignment = Alignment.Center
            ) {
                DotPulseIndicator(
                    state = if (isSending) "run" else "ai-inline",
                    size = 7.dp,
                    palette = palette
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    singleLine = true,
                    cursorBrush = SolidColor(palette.inkPrimary),
                    textStyle = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                text = "记一句或托付给参谋…",
                                style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                                maxLines = 1
                            )
                        }
                        inner()
                    }
                )
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDictate)
                    .semantics { contentDescription = "语音输入" },
                contentAlignment = Alignment.Center
            ) {
                DotIconMic(tint = palette.inkSecondary, size = 15.dp)
            }

            Surface(
                onClick = onSend,
                shape = CircleShape,
                color = if (text.trim().isNotEmpty()) palette.capsuleBg else palette.subtleFill,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    DotIconSend(
                        tint = if (text.trim().isNotEmpty()) palette.capsuleText else palette.inkSecondary,
                        size = 14.dp
                    )
                }
            }
        }
    }
}

/**
 * 58dp Flow-Only Wisteria SweepGradient Capsule (border glow only, solid inner fill).
 */
@Composable
private fun ProactiveMorphingCapsule(
    title: String,
    subtitle: String,
    palette: DotPalette,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "wisteriaFlow")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "flowAngle"
    )
    val glowArgb = remember(palette.isDark) {
        palette.wisteriaGlowStops.map { it.toArgb() }.toIntArray()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(29.dp))
            .background(palette.cardFront)
            .drawWithContent {
                drawContent()
                val strokeW = 1.8.dp.toPx()
                val radius = 29.dp.toPx()
                val inset = strokeW / 2f
                val shader = AndroidSweepGradient(center.x, center.y, glowArgb, null).apply {
                    val m = Matrix()
                    m.setRotate(angle, center.x, center.y)
                    setLocalMatrix(m)
                }
                val brush = object : ShaderBrush() {
                    override fun createShader(size: Size): Shader = shader
                }
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokeW, size.height - strokeW),
                    cornerRadius = CornerRadius(radius - inset, radius - inset),
                    style = Stroke(width = strokeW)
                )
            }
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DotPulseIndicator(state = "ai-focus", size = 7.dp, palette = palette)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = subtitle,
                    style = dotBodyStyle(size = 11.sp, color = palette.proactiveInk, weight = FontWeight.Medium),
                    maxLines = 1
                )
                Text(
                    text = title,
                    style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = palette.subtleFill,
                modifier = Modifier.size(26.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    DotIconClose(tint = palette.inkTertiary, size = 11.dp)
                }
            }
        }
    }
}
