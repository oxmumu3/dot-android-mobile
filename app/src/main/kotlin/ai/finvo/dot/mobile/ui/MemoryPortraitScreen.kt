package ai.finvo.dot.mobile.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import ai.finvo.dot.mobile.core.DotMemoryItem
import ai.finvo.dot.mobile.core.DotRoutine
import ai.finvo.dot.mobile.core.DotStoreViewModel
import kotlinx.coroutines.launch

@Composable
fun MemoryPortraitScreen(
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val scope = rememberCoroutineScope()

    val allMemories = remember(snap.memoryItems, snap.traits, snap.notes) { store.memoryItems(snap) }
    val budgetBytes = 4096
    val usedBytes = remember(snap.memoryUsageBytes, allMemories) {
        val utf8Sum = allMemories.sumOf { it.text.toByteArray(Charsets.UTF_8).size }
        maxOf(snap.memoryUsageBytes ?: 0, utf8Sum)
    }
    val progress = (usedBytes.toFloat() / budgetBytes.toFloat()).coerceIn(0f, 1f)

    var addMode by remember { mutableStateOf("note") } // preference | note | routine
    var addText by remember { mutableStateOf("") }
    var inspectingItem by remember { mutableStateOf<DotMemoryItem?>(null) }

    val preferences = remember(allMemories) {
        allMemories.filter {
            it.category.lowercase() in setOf("preference", "trait") || it.category.contains("偏好")
        }
    }
    val facts = remember(allMemories) {
        allMemories.filter {
            it.category.lowercase() in setOf("fact", "people", "person") || it.category.contains("事实") || it.category.contains("人脉")
        }
    }
    val notes = remember(allMemories) {
        val takenIds = (preferences + facts).map { it.id }.toSet()
        allMemories.filter { it.id !in takenIds }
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
            leadMuted = "关于你的习惯、人脉与避讳，",
            mainLine = "只记精炼的 4 KB，句句由你做主。",
            palette = palette
        )

        // 4 KB Memory Usage Meter Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dotPrimarySurfaceCard(palette)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("随身记忆盒容量", style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium))
                Spacer(Modifier.weight(1f))
                Text(
                    text = "$usedBytes / $budgetBytes B · ${allMemories.size} 条",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(palette.subtleFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(if (progress > 0.85f) palette.statusWait else palette.statusDone)
                )
            }
            Text(
                text = "任何一条都可以随时修改、暂停引用或彻底忘掉。",
                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
            )
        }

        // Quick Add Bar (Preference / Note / Routine)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.card)
                .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("preference" to "长期偏好", "note" to "随记近况", "routine" to "定时例行").forEach { (key, label) ->
                    val active = addMode == key
                    Surface(
                        onClick = { addMode = key },
                        shape = CircleShape,
                        color = if (active) palette.capsuleBg else palette.cardFront,
                        border = BorderStroke(1.dp, if (active) palette.capsuleBg else palette.hairline)
                    ) {
                        Text(
                            text = label,
                            style = dotBodyStyle(
                                size = 12.sp,
                                color = if (active) palette.capsuleText else palette.inkSecondary,
                                weight = if (active) FontWeight.Medium else FontWeight.Normal
                            ),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.canvas)
                        .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    BasicTextField(
                        value = addText,
                        onValueChange = { addText = it },
                        singleLine = true,
                        cursorBrush = SolidColor(palette.inkPrimary),
                        textStyle = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            val placeholder = when (addMode) {
                                "preference" -> "例如：给客户写信前先确认对方名号与称谓"
                                "routine" -> "例如：每周五 17:00 汇总本周进展发我"
                                else -> "记一条近况、约定或重要联系人信息…"
                            }
                            if (addText.isEmpty()) {
                                Text(placeholder, style = dotBodyStyle(size = 12.5.sp, color = palette.inkGhost), maxLines = 1)
                            }
                            inner()
                        }
                    )
                }

                DotPrimaryCapsule(
                    title = "存入",
                    enabled = addText.trim().isNotEmpty(),
                    palette = palette,
                    onClick = {
                        val txt = addText.trim()
                        addText = ""
                        scope.launch {
                            if (addMode == "routine") {
                                store.addRoutineFromText(txt)
                            } else {
                                store.addMemoryItem(txt, addMode)
                            }
                        }
                    }
                )
            }
        }

        // Routines Section
        if (snap.routines.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DotSectionHeader(title = "贴身例行与守候", palette = palette, trailing = "${snap.routines.size}")
                snap.routines.forEach { routine ->
                    RoutineCardRow(
                        routine = routine,
                        palette = palette,
                        onToggle = { store.toggleRoutine(routine) },
                        onRunNow = { store.runRoutineNow(routine.id) }
                    )
                }
            }
        }

        // Memory Buckets
        MemoryBucketSection(
            title = "长期偏好",
            items = preferences,
            emptyHint = "暂未记入偏好，可直接在上方添加你的行事习惯。",
            palette = palette,
            onInspect = { inspectingItem = it }
        )

        if (facts.isNotEmpty()) {
            MemoryBucketSection(
                title = "重要事实与人脉",
                items = facts,
                emptyHint = "",
                palette = palette,
                onInspect = { inspectingItem = it }
            )
        }

        MemoryBucketSection(
            title = "近况与随手记",
            items = notes,
            emptyHint = "还没记录近况随记，随时在底部输入框顺手记一句。",
            palette = palette,
            onInspect = { inspectingItem = it }
        )
    }

    inspectingItem?.let { target ->
        MemoryDetailDialog(
            item = target,
            palette = palette,
            onDismiss = { inspectingItem = null },
            onSave = { updatedText ->
                scope.launch {
                    if (store.updateMemoryItem(target, updatedText)) inspectingItem = null
                }
            },
            onToggleActive = {
                scope.launch {
                    store.toggleMemoryItem(target)
                    inspectingItem = null
                }
            },
            onDelete = {
                scope.launch {
                    store.deleteMemoryItem(target)
                    inspectingItem = null
                }
            }
        )
    }
}

@Composable
private fun RoutineCardRow(
    routine: DotRoutine,
    palette: DotPalette,
    onToggle: () -> Unit,
    onRunNow: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, if (routine.active) palette.proactiveBorder else palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                DotPulseIndicator(state = if (routine.active) "ai-inline" else "quiet", size = 6.dp, palette = palette)
                Text(
                    text = routine.title,
                    style = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                DotSwitchControl(
                    checked = routine.active,
                    onCheckedChange = { onToggle() },
                    palette = palette,
                    onText = "守候中",
                    offText = "已暂停"
                )
            }
            Text(
                text = "${routine.scheduleLabel}${if (!routine.nextRunLabel.isNullOrBlank()) " · ${routine.nextRunLabel}" else ""}",
                style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary)
            )
            val receipt = routine.lastResultSummary?.takeIf { it.isNotBlank() }
                ?: routine.lastReceipt?.takeIf { it.isNotBlank() }
                ?: routine.instruction.takeIf { it.isNotBlank() }
            if (!receipt.isNullOrBlank()) {
                Text(
                    text = receipt,
                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DotSecondaryCapsule(title = "试跑一次", palette = palette, onClick = onRunNow)
                if (!routine.lastRunAt.isNullOrBlank()) {
                    Text(
                        text = "上次执行 ${routine.lastRunAt.take(16).replace("T", " ")}",
                        style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryBucketSection(
    title: String,
    items: List<DotMemoryItem>,
    emptyHint: String,
    palette: DotPalette,
    onInspect: (DotMemoryItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DotSectionHeader(title = title, palette = palette, trailing = if (items.isEmpty()) null else "${items.size}")
        if (items.isEmpty()) {
            if (emptyHint.isNotBlank()) {
                Text(emptyHint, style = dotBodyStyle(size = 12.5.sp, color = palette.inkTertiary))
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(16.dp))
            ) {
                items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onInspect(item) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DotPulseIndicator(
                            state = if (item.active) "done" else "quiet",
                            size = 5.5.dp,
                            palette = palette
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = item.text,
                                style = dotBodyStyle(
                                    size = 13.5.sp,
                                    color = if (item.active) palette.inkPrimary else palette.inkTertiary,
                                    lineHeight = 19.sp
                                )
                            )
                            val provenanceText = listOfNotNull(
                                item.provenance.takeIf { it.isNotBlank() },
                                item.relativeTime?.takeIf { it.isNotBlank() },
                                if (!item.active) "已暂停引用" else null
                            ).joinToString(" · ")
                            if (provenanceText.isNotBlank()) {
                                Text(provenanceText, style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                            }
                        }
                        DotTrailingChevron(palette = palette)
                    }
                    if (idx < items.lastIndex) {
                        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(horizontal = 14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryDetailDialog(
    item: DotMemoryItem,
    palette: DotPalette,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onToggleActive: () -> Unit,
    onDelete: () -> Unit
) {
    var editingText by remember(item.id) { mutableStateOf(item.text) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.cardFront,
            border = BorderStroke(1.dp, palette.borderStrong)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "核对这条记忆",
                    style = dotEditorialTextStyle(size = 19.sp, color = palette.inkPrimary)
                )
                if (item.provenance.isNotBlank()) {
                    Text(
                        text = "来源：${item.provenance}",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary)
                    )
                }
                if (item.effect.isNotBlank()) {
                    Text(
                        text = "生效范围：${item.effect}",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.canvas)
                        .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = editingText,
                        onValueChange = { editingText = it },
                        cursorBrush = SolidColor(palette.inkPrimary),
                        textStyle = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 20.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DotPrimaryCapsule(
                        title = "保存修改",
                        enabled = editingText.trim().isNotEmpty(),
                        palette = palette,
                        onClick = { onSave(editingText.trim()) }
                    )
                    DotSecondaryCapsule(
                        title = if (item.active) "暂停引用" else "恢复引用",
                        palette = palette,
                        onClick = onToggleActive
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DotLinkButton(
                        title = "忘掉这条记忆",
                        palette = palette,
                        color = palette.statusOverdue,
                        onClick = onDelete
                    )
                    DotLinkButton(
                        title = "关闭",
                        palette = palette,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}
