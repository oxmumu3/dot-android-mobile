package ai.finvo.dot.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ai.finvo.dot.mobile.core.DotChatMarkdownParser
import ai.finvo.dot.mobile.core.DotCylinderPose
import ai.finvo.dot.mobile.core.DotDossier
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun DotCylinderCarousel(
    items: List<DotDossier>,
    palette: DotPalette,
    onOpenCard: (DotDossier) -> Unit,
    onPrimaryCardAction: (DotDossier) -> Unit,
    onDismissProactiveCard: (DotDossier) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val count = items.size
    val theta = remember { Animatable(0f) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var accumulatedDrag by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val idsKey = remember(items) { items.joinToString("|") { it.id } }
    LaunchedEffect(idsKey) {
        val clamped = currentIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
        currentIndex = clamped
        theta.snapTo(clamped.toFloat())
    }

    fun normalizeIndex(target: Int): Int {
        if (count <= 0) return 0
        return ((target % count) + count) % count
    }

    fun settleTo(targetRaw: Float) {
        scope.launch {
            val snappedInt = targetRaw.roundToInt()
            val normalized = normalizeIndex(snappedInt)
            currentIndex = normalized
            theta.animateTo(
                targetValue = snappedInt.toFloat(),
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            theta.snapTo(normalized.toFloat())
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(DotCylinderPose.STAGE_HEIGHT.dp)
                .pointerInput(count) {
                    val cardWidthPx = with(density) { DotCylinderPose.CARD_WIDTH.dp.toPx() }
                    detectHorizontalDragGestures(
                        onDragStart = {
                            accumulatedDrag = 0f
                            scope.launch { theta.stop() }
                        },
                        onDragCancel = {
                            settleTo(theta.value)
                        },
                        onDragEnd = {
                            val shift = when {
                                accumulatedDrag < -44f -> 1f
                                accumulatedDrag > 44f -> -1f
                                else -> 0f
                            }
                            if (count <= 1) {
                                settleTo(0f)
                            } else {
                                settleTo(theta.value + shift * 0.36f)
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumulatedDrag += dragAmount
                            val deltaIdx = -dragAmount / (cardWidthPx * 0.92f)
                            scope.launch {
                                if (count <= 1) {
                                    theta.snapTo((theta.value + deltaIdx * 0.28f).coerceIn(-0.22f, 0.22f))
                                } else {
                                    theta.snapTo(theta.value + deltaIdx)
                                }
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val availWidthDp = maxWidth.value
            val stageScale = (availWidthDp / DotCylinderPose.STAGE_WIDTH.toFloat()).coerceIn(0.84f, 1.04f)
            val cardW = (DotCylinderPose.CARD_WIDTH * stageScale).dp
            val cardH = DotCylinderPose.CARD_HEIGHT.dp

            val indexedPoses = items.mapIndexed { idx, item ->
                val pose = DotCylinderPose.forIndex(
                    index = idx,
                    theta = theta.value.toDouble(),
                    count = count
                )
                Triple(idx, item, pose)
            }.sortedBy { it.third.zIndex }

            indexedPoses.forEach { (idx, item, pose) ->
                if (!pose.isVisible) return@forEach
                val xPx = with(density) { (pose.x * stageScale).dp.toPx() }
                val yPx = with(density) { pose.y.dp.toPx() }
                val scaleF = pose.scale.toFloat()

                Box(
                    modifier = Modifier
                        .zIndex(pose.zIndex.toFloat())
                        .size(width = cardW, height = cardH)
                        .graphicsLayer {
                            translationX = xPx
                            translationY = yPx
                            scaleX = scaleF
                            scaleY = scaleF
                            rotationY = pose.yawDeg.toFloat()
                            alpha = pose.opacity.toFloat()
                            cameraDistance = 24f * density.density
                        }
                ) {
                    DotFocusCardFace(
                        item = item,
                        isFront = pose.isFront,
                        shadeOpacity = pose.shadeOpacity.toFloat(),
                        palette = palette,
                        onTap = {
                            if (pose.isFront) {
                                onOpenCard(item)
                            } else {
                                settleTo(idx.toFloat())
                            }
                        },
                        onPrimaryAction = { onPrimaryCardAction(item) },
                        onDismissProactive = { onDismissProactiveCard(item) }
                    )
                }
            }
        }

        if (count > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(count) { idx ->
                    val active = idx == currentIndex
                    Box(
                        modifier = Modifier
                            .size(if (active) 5.5.dp else 4.dp)
                            .clip(CircleShape)
                            .background(if (active) palette.inkPrimary else palette.inkGhost)
                            .clickable { settleTo(idx.toFloat()) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DotFocusCardFace(
    item: DotDossier,
    isFront: Boolean,
    shadeOpacity: Float,
    palette: DotPalette,
    onTap: () -> Unit,
    onPrimaryAction: () -> Unit,
    onDismissProactive: () -> Unit
) {
    val isMicroCard = item.isMicroCard && item.microCard != null
    val isOutreach = item.isProactiveOutreach
    val isPrebake = item.isUnreviewedPrebake
    val isProactive = item.isProactiveCard
    val statusState = when {
        isMicroCard -> if (item.microCard?.isPending == true) "wait" else if (item.microCard?.isPaused == true) "overdue" else "done"
        isProactive -> "ai-focus"
        else -> item.status
    }
    val steps = if (item.artifactKind == "none") emptyList() else item.checklist.orEmpty()
    val checkedCount = steps.count { it.checked }
    val realMarkdown = item.realMarkdown
    val isDocument = realMarkdown != null

    val previewSteps = remember(steps) {
        val inProg = steps.firstOrNull { it.isInProgress }
        val pend = steps.firstOrNull { !it.checked && !it.isInProgress }
        when {
            inProg != null && pend != null -> listOf(inProg, pend)
            else -> {
                val done = steps.lastOrNull { it.checked }
                val next = inProg ?: pend
                if (done != null && next != null) listOf(done, next) else steps.take(2)
            }
        }
    }

    val quote = remember(item.artifactMarkdown, item.summary) {
        var firstParagraph: String? = null
        val lines = item.artifactMarkdown?.replace("\r\n", "\n")?.split("\n").orEmpty()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("```") || line == "---") continue
            firstParagraph = DotChatMarkdownParser.plainTextLine(line, dropStandaloneRefLinks = true)
            if (firstParagraph.isNotEmpty()) break
        }
        firstParagraph?.takeIf { it.isNotEmpty() } ?: item.summary
    }

    val summaryText = remember(item) {
        val clean = item.summary.trim()
        if (clean.isNotEmpty()) clean
        else if (!isOutreach && !item.whyHere.isNullOrBlank()) item.whyHere.trim()
        else item.messages?.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.text.orEmpty()
    }

    val shape = RoundedCornerShape(DotCylinderPose.CORNER_RADIUS.dp)
    val borderColor = if (isProactive) palette.proactiveHalo else palette.borderStrong
    val cardElevation = if (isFront) 6.dp else 1.dp

    Surface(
        shape = shape,
        color = palette.cardFront,
        border = BorderStroke(if (isProactive && isFront) 1.2.dp else 1.dp, borderColor),
        shadowElevation = cardElevation,
        modifier = Modifier
            .fillMaxSize()
            .shadow(cardElevation, shape, spotColor = palette.cardShadow)
            .clip(shape)
            .clickable(onClick = onTap)
            .semantics {
                contentDescription = "${item.title}，${if (isMicroCard) "个人微卡片" else if (isOutreach) "参谋新报" else if (isPrebake) "参谋预办" else item.editorialStatusLabel}"
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                if (isMicroCard && item.microCard != null) {
                    DotMicroCardCarouselBody(card = item.microCard, palette = palette)
                } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(end = if (isProactive) 24.dp else 0.dp)
                    ) {
                        DotPulseIndicator(state = statusState, size = 6.dp, palette = palette)
                        Text(
                            text = when {
                                isOutreach -> "参谋新报"
                                isPrebake -> "参谋预办"
                                else -> item.editorialStatusLabel
                            },
                            style = dotBodyStyle(
                                size = 10.5.sp,
                                color = palette.statusColor(statusState),
                                weight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                        if (isOutreach) {
                            if (!item.whyHere.isNullOrBlank()) {
                                Text(
                                    text = "· ${item.whyHere}",
                                    style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (!isPrebake) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = item.editorialWorkspaceTitle,
                                style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = item.title,
                        style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary, lineHeight = 22.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    HorizontalDivider(color = palette.hairline)

                    if (isDocument || steps.isNotEmpty()) {
                        val whyText = item.whyHere?.takeIf { it.isNotBlank() } ?: summaryText
                        if (whyText.isNotBlank()) {
                            Text(
                                text = whyText,
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary, lineHeight = 16.5.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isDocument) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(1.5.dp)
                                        .height(26.dp)
                                        .background(palette.borderStrong)
                                )
                                Text(
                                    text = quote,
                                    style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary, lineHeight = 15.sp),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                previewSteps.forEach { step ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (step.isInProgress && !isPrebake) {
                                            DotPulseIndicator(state = "run", size = 5.dp, palette = palette)
                                        } else if (step.checked) {
                                            DotIconCheck(tint = palette.statusDone, size = 10.dp)
                                        } else {
                                            DotIconOutlineCircle(tint = palette.inkTertiary, size = 10.dp)
                                        }
                                        Text(
                                            text = step.text,
                                            style = dotBodyStyle(
                                                size = 10.5.sp,
                                                color = if (step.isInProgress) palette.inkPrimary else palette.inkTertiary
                                            ).copy(textDecoration = if (step.checked) TextDecoration.LineThrough else null),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(54.dp)
                                    .background(if (isProactive) palette.proactiveHalo else palette.borderStrong)
                            )
                            Text(
                                text = summaryText.ifBlank { "轻触查看最新进展与详情。" },
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary, lineHeight = 17.sp),
                                maxLines = if (isOutreach) 4 else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = palette.hairline)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isMicroCard) {
                            Text(
                                text = "查看明细与操作",
                                style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary),
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isOutreach) {
                            DotPulseIndicator(state = "ai-inline", size = 5.dp, palette = palette)
                            Text(
                                text = "查看全文与链接",
                                style = dotBodyStyle(size = 11.sp, color = palette.proactiveInk),
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (isPrebake) {
                            DotPulseIndicator(state = "ai-inline", size = 5.dp, palette = palette)
                            Text(
                                text = if (steps.isEmpty()) "查看预办" else "$checkedCount/${steps.size} 步 · 查看",
                                style = dotBodyStyle(size = 11.sp, color = palette.proactiveInk),
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (realMarkdown != null) {
                            Text(
                                text = "${item.artifactWordCount ?: realMarkdown.length} 字 · 成稿",
                                style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary),
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Text(
                                text = if (steps.isEmpty()) "查看会话" else "$checkedCount/${steps.size} 步 · 详情",
                                style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary),
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (isFront) {
                            Surface(
                                onClick = onPrimaryAction,
                                shape = CircleShape,
                                color = if (isProactive) palette.proactiveInk.copy(alpha = 0.08f) else Color.Transparent,
                                border = BorderStroke(1.dp, if (isProactive) palette.proactiveHalo else palette.borderStrong)
                            ) {
                                Text(
                                    text = when {
                                        isMicroCard -> "刷新"
                                        isOutreach -> "回一句"
                                        isPrebake -> "留用"
                                        else -> "办妥"
                                    },
                                    style = dotBodyStyle(
                                        size = 10.5.sp,
                                        color = if (isProactive) palette.proactiveInk else palette.inkTertiary,
                                        weight = if (isProactive) FontWeight.Medium else FontWeight.Normal
                                    ),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (isProactive && isFront) {
                Surface(
                    onClick = onDismissProactive,
                    shape = CircleShape,
                    color = palette.subtleFill,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .size(22.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        DotIconClose(tint = palette.inkTertiary, size = 10.dp)
                    }
                }
            }

            if (shadeOpacity > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.canvas.copy(alpha = (shadeOpacity * 0.28f).coerceIn(0f, 0.35f)))
                )
            }
        }
    }
}
