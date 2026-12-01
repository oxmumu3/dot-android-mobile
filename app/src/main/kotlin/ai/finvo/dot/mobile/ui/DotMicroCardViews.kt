package ai.finvo.dot.mobile.ui

import ai.finvo.dot.mobile.core.DotMicroCard
import ai.finvo.dot.mobile.core.DotMicroCardBlock
import ai.finvo.dot.mobile.core.DotStoreViewModel
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private fun microCardToneColor(tone: String, palette: DotPalette): Color = when (tone.lowercase()) {
    "up", "done", "ok" -> palette.statusDone
    "warn", "wait" -> palette.statusWait
    "alert", "stuck", "down", "overdue" -> palette.statusOverdue
    "run" -> palette.statusRun
    else -> palette.inkSecondary
}

private fun microCardDotState(card: DotMicroCard): String = when {
    card.isPending -> "wait"
    card.isPaused -> "overdue"
    else -> "done"
}

@Composable
fun DotMicroSparkline(
    points: List<Double>,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val clean = remember(points) { points.filter { it.isFinite() } }
    Canvas(modifier = modifier) {
        if (clean.size < 2) return@Canvas
        val minVal = clean.minOrNull() ?: 0.0
        val maxVal = clean.maxOrNull() ?: 1.0
        val span = (maxVal - minVal).coerceAtLeast(1e-6)
        val w = size.width.coerceAtLeast(1f)
        val topPad = 3.dp.toPx()
        val h = (size.height - topPad * 2).coerceAtLeast(4f)

        val coords = clean.mapIndexed { idx, v ->
            val x = w * idx.toFloat() / (clean.size - 1).coerceAtLeast(1).toFloat()
            val y = topPad + h * (1f - ((v - minVal) / span).toFloat())
            Offset(x, y)
        }

        val fillPath = Path().apply {
            val first = coords.first()
            val last = coords.last()
            moveTo(first.x, size.height)
            lineTo(first.x, first.y)
            for (pt in coords.drop(1)) lineTo(pt.x, pt.y)
            lineTo(last.x, size.height)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                listOf(
                    palette.inkSecondary.copy(alpha = if (palette.isDark) 0.22f else 0.14f),
                    Color.Transparent
                )
            )
        )

        val strokePath = Path().apply {
            val first = coords.first()
            moveTo(first.x, first.y)
            for (pt in coords.drop(1)) lineTo(pt.x, pt.y)
        }
        drawPath(
            path = strokePath,
            color = palette.inkPrimary.copy(alpha = 0.84f),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val last = coords.last()
        drawCircle(
            color = palette.statusDone,
            radius = 2.8.dp.toPx(),
            center = last
        )
    }
}

@Composable
fun DotMicroCardBlockContent(
    block: DotMicroCardBlock,
    palette: DotPalette,
    compact: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        if (!compact && block.label.isNotBlank()) {
            Text(
                text = block.label,
                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium)
            )
        }

        when (block.type) {
            "metric_strip" -> {
                val items = block.items.orEmpty().take(if (compact) 3 else 4)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
                ) {
                    items.forEach { item ->
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = item.value,
                                style = dotEditorialTextStyle(size = if (compact) 15.5.sp else 20.sp, color = palette.inkPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.label,
                                style = dotBodyStyle(size = if (compact) 9.5.sp else 11.sp, color = palette.inkTertiary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.delta.isNotBlank()) {
                                Text(
                                    text = item.delta,
                                    style = dotBodyStyle(
                                        size = if (compact) 9.5.sp else 10.5.sp,
                                        color = microCardToneColor(item.tone, palette),
                                        weight = FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            "sparkline" -> {
                val pts = block.points.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    DotMicroSparkline(
                        points = pts,
                        palette = palette,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compact) 22.dp else 52.dp)
                    )
                    if (!block.caption.isNullOrBlank()) {
                        Text(
                            text = block.caption,
                            style = dotBodyStyle(size = if (compact) 9.5.sp else 11.sp, color = palette.inkTertiary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            "status_list" -> {
                val rows = block.rows.orEmpty().take(if (compact) 2 else 16)
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DotPulseIndicator(state = row.dot, size = if (compact) 5.dp else 6.dp, palette = palette)
                            Text(
                                text = row.name,
                                style = dotBodyStyle(size = if (compact) 10.5.sp else 12.5.sp, color = palette.inkPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = row.value,
                                style = dotBodyStyle(size = if (compact) 10.5.sp else 12.5.sp, color = palette.inkSecondary),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            "progress_bar" -> {
                val bars = block.bars.orEmpty().take(if (compact) 2 else 8)
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
                    bars.forEach { bar ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bar.name,
                                    style = dotBodyStyle(size = if (compact) 10.5.sp else 12.sp, color = palette.inkPrimary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = bar.label,
                                    style = dotBodyStyle(size = if (compact) 10.sp else 11.5.sp, color = palette.inkSecondary),
                                    maxLines = 1
                                )
                            }
                            val ratio = (bar.pct / 100.0).toFloat().coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (compact) 4.dp else 5.dp)
                                    .clip(CircleShape)
                                    .background(palette.subtleFill)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio)
                                        .height(if (compact) 4.dp else 5.dp)
                                        .clip(CircleShape)
                                        .background(palette.statusDone.copy(alpha = 0.85f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DotMicroCardCarouselBody(
    card: DotMicroCard,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val dotState = microCardDotState(card)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            DotPulseIndicator(state = dotState, size = 6.dp, palette = palette)
            Text(
                text = when {
                    card.isPending -> "待启用 · 微卡片"
                    card.isPaused -> "已暂停 · ${card.updatedLabel}"
                    else -> "微卡片 · ${card.updatedLabel}"
                },
                style = dotBodyStyle(
                    size = 10.5.sp,
                    color = palette.statusColor(dotState),
                    weight = FontWeight.Medium
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = card.cadenceLabel,
                style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary),
                maxLines = 1
            )
        }

        Text(
            text = card.title,
            style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary, lineHeight = 22.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        HorizontalDivider(color = palette.hairline)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            card.blocks.take(2).forEach { block ->
                DotMicroCardBlockContent(block = block, palette = palette, compact = true)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DotMicroCardDetailDialog(
    card: DotMicroCard,
    store: DotStoreViewModel,
    palette: DotPalette,
    onDismiss: () -> Unit
) {
    val uiState by store.uiState.collectAsState()
    val current = uiState.snapshot.microCards.firstOrNull { it.id == card.id } ?: card
    val isRefreshing = current.id in uiState.refreshingMicroCardIds
    val dotState = microCardDotState(current)
    var confirmDelete by remember { mutableStateOf(false) }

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
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    DotPulseIndicator(state = dotState, size = 6.5.dp, palette = palette)
                    Text(
                        text = "${current.updatedLabel} · ${current.cadenceLabel}",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary)
                    )
                }
                DotLinkButton(title = "完成", palette = palette, onClick = onDismiss)
            }
            HorizontalDivider(color = palette.hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = current.title,
                    style = dotEditorialTextStyle(size = 22.sp, color = palette.inkPrimary, lineHeight = 29.sp)
                )
                Text(
                    text = current.sourceSummary,
                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary)
                )

                if (current.isPending) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.subtleFill,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "此卡片尚未正式启用，确认后将按设定节律只读采样。",
                                style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary),
                                modifier = Modifier.weight(1f)
                            )
                            DotPrimaryCapsule(
                                title = "确认启用",
                                palette = palette,
                                onClick = { store.approveMicroCard(current, pinnedToToday = true) }
                            )
                        }
                    }
                }

                if (current.consecutiveFailures > 0 && !current.lastError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.statusOverdue.copy(alpha = 0.08f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "最近采样异常（${current.consecutiveFailures}/3）：${current.lastError}",
                            style = dotBodyStyle(size = 12.sp, color = palette.statusOverdue),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                current.blocks.forEach { block ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.cardFront,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(modifier = Modifier.padding(14.dp)) {
                            DotMicroCardBlockContent(block = block, palette = palette, compact = false)
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    DotPrimaryCapsule(
                        title = if (isRefreshing) "刷新中…" else "立即刷新",
                        enabled = !isRefreshing,
                        palette = palette,
                        onClick = { store.refreshMicroCard(current, live = true) }
                    )
                    DotSecondaryCapsule(
                        title = if (current.pinnedToToday) "移出今日焦点" else "钉到今日焦点",
                        palette = palette,
                        onClick = { store.toggleMicroCardPin(current) }
                    )
                    DotSecondaryCapsule(
                        title = "发到微信核验",
                        palette = palette,
                        onClick = { store.shareMicroCardToWeChat(current) }
                    )
                    DotSecondaryCapsule(
                        title = "在对话中微调",
                        palette = palette,
                        onClick = { store.editMicroCardInChat(current) }
                    )
                    Text(
                        text = "移除",
                        style = dotBodyStyle(size = 12.sp, color = palette.statusOverdue, weight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { confirmDelete = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = palette.cardFront,
            titleContentColor = palette.inkPrimary,
            textContentColor = palette.inkSecondary,
            title = { Text("确定移除「${current.title}」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        store.deleteMicroCard(current)
                        onDismiss()
                    }
                ) {
                    Text("移除微卡片", color = palette.statusOverdue)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消", color = palette.inkSecondary)
                }
            }
        )
    }
}

@Composable
fun DotMicroCardsArchiveSection(
    cards: List<DotMicroCard>,
    searchText: String,
    palette: DotPalette,
    onOpenCard: (DotMicroCard) -> Unit
) {
    val filtered = remember(cards, searchText) {
        val q = searchText.trim().lowercase()
        if (q.isEmpty()) cards
        else cards.filter {
            it.title.lowercase().contains(q) ||
                it.sourceSummary.lowercase().contains(q) ||
                it.shareSummary.lowercase().contains(q)
        }
    }

    if (filtered.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "还没有个人宣纸微卡片，可在对话中向参谋提出需要长期留意的数据视图。",
                style = dotBodyStyle(size = 12.5.sp, color = palette.inkTertiary),
                modifier = Modifier.padding(14.dp)
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            filtered.forEach { card ->
                val dotState = microCardDotState(card)
                Surface(
                    onClick = { onOpenCard(card) },
                    shape = RoundedCornerShape(16.dp),
                    color = palette.cardFront,
                    border = BorderStroke(1.dp, palette.borderStrong),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DotPulseIndicator(state = dotState, size = 5.5.dp, palette = palette)
                            Surface(shape = CircleShape, color = palette.subtleFill) {
                                Text(
                                    text = when {
                                        card.pinnedToToday -> "微卡片 · 今日置顶"
                                        card.isPending -> "微卡片 · 待启用"
                                        else -> "微卡片"
                                    },
                                    style = dotBodyStyle(
                                        size = 10.5.sp,
                                        color = if (card.pinnedToToday) palette.statusDone else palette.inkSecondary,
                                        weight = FontWeight.Medium
                                    ),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${card.updatedLabel} · ${card.cadenceLabel}",
                                style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                            )
                        }

                        Text(
                            text = card.title,
                            style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary, lineHeight = 22.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val firstBlock = card.blocks.firstOrNull()
                        if (firstBlock != null) {
                            DotMicroCardBlockContent(block = firstBlock, palette = palette, compact = true)
                        } else {
                            Text(
                                text = card.sourceSummary,
                                style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
