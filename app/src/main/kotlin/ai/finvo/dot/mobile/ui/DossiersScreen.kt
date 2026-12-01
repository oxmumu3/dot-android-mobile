package ai.finvo.dot.mobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ai.finvo.dot.mobile.core.DotDesktopQuestion
import ai.finvo.dot.mobile.core.DotDesktopQuestionAnswer
import ai.finvo.dot.mobile.core.DotDossier
import ai.finvo.dot.mobile.core.DotOutgoingAttachment
import ai.finvo.dot.mobile.core.DotOutputItem
import ai.finvo.dot.mobile.core.DotPendingDesktopInput
import ai.finvo.dot.mobile.core.DotStoreViewModel
import ai.finvo.dot.mobile.core.DotWorkstream
import ai.finvo.dot.mobile.core.DotWorkspaceSessionGroup
import ai.finvo.dot.mobile.system.DotImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DossiersScreen(
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val active = remember(snap.dossiers) { store.activeDossiers(snap) }
    val archived = remember(snap.dossiers) { store.archivedDossiers(snap) }
    val allGroups = remember(uiState.allSessions) { DotWorkspaceSessionGroup.group(uiState.allSessions) }

    var showNewSessionDialog by remember { mutableStateOf(false) }
    var newSessionInitialWorkspace by remember { mutableStateOf<String?>(null) }
    var showArchivedFold by remember { mutableStateOf(false) }
    val groupExpanded = remember { mutableStateMapOf<String, Boolean>() }
    val groupShowAll = remember { mutableStateMapOf<String, Boolean>() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DotEditorialGreeting(
                leadMuted = if (active.isEmpty()) "暂未立卷，" else "手头有 ${active.size} 卷档案，",
                mainLine = if (active.isEmpty()) "可随时直接开启桌面工作区。" else "电脑和手机同源推进。",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            if (snap.authorizedWorkspaces.isNotEmpty() || uiState.activeBaseUrl != null) {
                DotSecondaryCapsule(
                    title = "+ 新会话",
                    palette = palette,
                    onClick = {
                        newSessionInitialWorkspace = null
                        showNewSessionDialog = true
                    }
                )
            }
        }

        if (snap.pendingInputs.isNotEmpty()) {
            DesktopPendingInputSection(
                store = store,
                inputs = snap.pendingInputs,
                palette = palette,
                showOpenSessionLink = true
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "工作与对话",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, weight = FontWeight.Medium),
                    modifier = Modifier.weight(1f)
                )
                DossiersScopeSwitch(
                    scope = uiState.dossiersScope,
                    curatedCount = active.size,
                    allTotalCount = uiState.allSessionsTotalCount ?: uiState.allSessions.size,
                    outputCount = maxOf(uiState.outputArchive.size, snap.recentOutputs.size),
                    palette = palette,
                    onSelect = { store.setDossiersScope(it) }
                )
            }

            if (uiState.dossiersScope == "all") {
                AllWorkspaceGroupsSection(
                    groups = allGroups,
                    workstreams = snap.workstreams,
                    isLoading = uiState.isLoadingAllSessions,
                    groupExpanded = groupExpanded,
                    groupShowAll = groupShowAll,
                    canCreateInWorkspace = { wsTitle ->
                        snap.authorizedWorkspaces.any { it.label == wsTitle } || uiState.activeBaseUrl != null
                    },
                    palette = palette,
                    onRefresh = { store.refreshAllSessions() },
                    onCreateInWorkspace = { wsTitle ->
                        newSessionInitialWorkspace = wsTitle
                        showNewSessionDialog = true
                    },
                    onOpenSession = { item -> store.openNavigationDossier(item) },
                    onOpenReader = { item -> store.openReaderDossier(item) },
                    onOpenWorkstreamWiki = { wikiKey, title -> store.openWorkstreamWiki(wikiKey, title) }
                )
            } else if (uiState.dossiersScope == "outputs") {
                OutputArchiveSection(
                    items = if (uiState.outputArchive.isNotEmpty()) uiState.outputArchive else snap.recentOutputs,
                    microCards = snap.microCards,
                    isLoading = uiState.isLoadingOutputArchive,
                    palette = palette,
                    onRefresh = { store.loadOutputArchive(silent = false) },
                    onOpenItem = { item -> store.openOutputItem(item) },
                    onOpenMicroCard = { card -> store.openMicroCard(card) }
                )
            } else {
                if (active.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "点右上角「+ 新会话」可直接从手机发起电脑工作区会话，或者从底部输入栏交代事项。",
                            style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    active.forEach { item ->
                        DossierCardRow(
                            item = item,
                            palette = palette,
                            onOpen = {
                                if (item.isProactiveOutreach) {
                                    item.proactiveOutreachMessageId?.let { store.openProactiveOutreach(it) }
                                        ?: store.openChatDrawer()
                                } else {
                                    store.openNavigationDossier(item)
                                }
                            },
                            onSecondaryAction = {
                                if (item.realMarkdown != null) {
                                    store.openReaderDossier(item)
                                } else {
                                    store.completeDossier(item)
                                }
                            }
                        )
                    }
                }
            }
        }

        if (uiState.dossiersScope != "all" && archived.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showArchivedFold = !showArchivedFold }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (showArchivedFold) {
                        DotIconChevronDown(tint = palette.inkTertiary, size = 13.dp)
                    } else {
                        DotIconChevronRight(tint = palette.inkTertiary, size = 13.dp)
                    }
                    Text(
                        text = "已办妥归档 · ${archived.size}",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, weight = FontWeight.Medium)
                    )
                }
                AnimatedVisibility(visible = showArchivedFold) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        archived.forEach { item ->
                            ArchivedDossierRow(
                                item = item,
                                palette = palette,
                                onOpenReader = {
                                    if (item.realMarkdown != null) store.openReaderDossier(item)
                                    else store.openNavigationDossier(item)
                                },
                                onReopen = { store.reopenDossier(item) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewSessionDialog) {
        NewDesktopSessionDialog(
            store = store,
            palette = palette,
            initialWorkspace = newSessionInitialWorkspace,
            onDismiss = {
                showNewSessionDialog = false
                newSessionInitialWorkspace = null
            }
        )
    }
}

@Composable
private fun DossiersScopeSwitch(
    scope: String,
    curatedCount: Int,
    allTotalCount: Int,
    outputCount: Int,
    palette: DotPalette,
    onSelect: (String) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = palette.subtleFill,
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            listOf(
                "curated" to if (curatedCount > 0) "焦点精筛 $curatedCount" else "焦点精筛",
                "all" to if (allTotalCount > 0) "全量会话 $allTotalCount" else "全量会话",
                "outputs" to if (outputCount > 0) "成品库 $outputCount" else "成品库"
            ).forEach { (key, label) ->
                val active = (scope == key) || (scope !in listOf("all", "outputs") && key == "curated")
                Surface(
                    onClick = { onSelect(key) },
                    shape = CircleShape,
                    color = if (active) palette.card else androidx.compose.ui.graphics.Color.Transparent
                ) {
                    Text(
                        text = label,
                        style = dotBodyStyle(
                            size = 11.sp,
                            color = if (active) palette.inkPrimary else palette.inkTertiary,
                            weight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AllWorkspaceGroupsSection(
    groups: List<DotWorkspaceSessionGroup>,
    workstreams: List<DotWorkstream>,
    isLoading: Boolean,
    groupExpanded: MutableMap<String, Boolean>,
    groupShowAll: MutableMap<String, Boolean>,
    canCreateInWorkspace: (String) -> Boolean,
    palette: DotPalette,
    onRefresh: () -> Unit,
    onCreateInWorkspace: (String) -> Unit,
    onOpenSession: (DotDossier) -> Unit,
    onOpenReader: (DotDossier) -> Unit,
    onOpenWorkstreamWiki: (String, String) -> Unit
) {
    if (isLoading && groups.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "正在同步工作区全部会话…",
                style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                modifier = Modifier.padding(16.dp)
            )
        }
        return
    }
    if (groups.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "连上电脑后可按工作区查看全部历史会话。",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                    modifier = Modifier.weight(1f)
                )
                DotLinkButton(title = "刷新", palette = palette, onClick = onRefresh)
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.forEach { group ->
            val expanded = groupExpanded[group.id] ?: group.defaultExpanded
            val showAll = groupShowAll[group.id] ?: false
            val visibleCount = if (showAll) group.sessions.size else group.initialVisibleCount
            val visibleSessions = group.sessions.take(visibleCount)
            val hiddenCount = (group.sessions.size - visibleSessions.size).coerceAtLeast(0)

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.card,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { groupExpanded[group.id] = !expanded }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (expanded) {
                            DotIconChevronDown(tint = palette.inkTertiary, size = 12.dp)
                        } else {
                            DotIconChevronRight(tint = palette.inkTertiary, size = 12.dp)
                        }
                        Text(
                            text = group.workspaceTitle,
                            style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (group.waitCount > 0) {
                            Text(
                                text = "${group.waitCount} 待定",
                                style = dotBodyStyle(size = 11.sp, color = palette.statusWait, weight = FontWeight.Medium)
                            )
                        }
                        if (group.runCount > 0) {
                            Text(
                                text = "${group.runCount} 进行",
                                style = dotBodyStyle(size = 11.sp, color = palette.statusRun, weight = FontWeight.Medium)
                            )
                        }
                        Text(
                            text = "${group.sessions.size}",
                            style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                        )
                        if (!group.isFallbackWorkspace && canCreateInWorkspace(group.workspaceTitle)) {
                            Surface(
                                onClick = { onCreateInWorkspace(group.workspaceTitle) },
                                shape = CircleShape,
                                color = palette.subtleFill
                            ) {
                                Text(
                                    text = "+",
                                    style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = expanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val stream = workstreams.firstOrNull { it.workspaceTitle == group.workspaceTitle }
                            if (stream != null && (stream.summary.isNotBlank() || stream.activeRoutineCount > 0 || !stream.wikiKey.isNullOrBlank())) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = palette.canvas,
                                    border = BorderStroke(1.dp, palette.hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            if (stream.summary.isNotBlank()) {
                                                Text(
                                                    text = stream.summary,
                                                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (stream.activeRoutineCount > 0 || stream.outputCount > 0) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    if (stream.activeRoutineCount > 0) {
                                                        Text("守候中 ${stream.activeRoutineCount} 项", style = dotBodyStyle(size = 10.5.sp, color = palette.statusDone))
                                                    }
                                                    if (stream.outputCount > 0) {
                                                        Text("成品 ${stream.outputCount} 篇", style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary))
                                                    }
                                                }
                                            }
                                        }
                                        val wikiKey = stream.wikiKey
                                        if (!wikiKey.isNullOrBlank()) {
                                            Surface(
                                                onClick = { onOpenWorkstreamWiki(wikiKey, stream.workspaceTitle) },
                                                shape = CircleShape,
                                                color = palette.subtleFill
                                            ) {
                                                Text(
                                                    text = "看档案",
                                                    style = dotBodyStyle(size = 11.sp, color = palette.proactiveInk, weight = FontWeight.Medium),
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            visibleSessions.forEach { session ->
                                Surface(
                                    onClick = {
                                        if (session.realMarkdown != null && session.isArchivedSession) {
                                            onOpenReader(session)
                                        } else {
                                            onOpenSession(session)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.cardFront,
                                    border = BorderStroke(1.dp, palette.hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (session.isActionableLiveSession) {
                                            DotPulseIndicator(state = session.status, size = 5.5.dp, palette = palette)
                                        }
                                        Text(
                                            text = session.title.ifBlank { "未命名会话" },
                                            style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val timeOrStatus = session.relativeTime?.takeIf { it.isNotBlank() } ?: session.editorialStatusLabel
                                        Text(
                                            text = timeOrStatus,
                                            style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                                        )
                                    }
                                }
                            }
                            if (hiddenCount > 0) {
                                DotLinkButton(
                                    title = "展开其余 $hiddenCount 条",
                                    palette = palette,
                                    onClick = { groupShowAll[group.id] = true }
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
private fun DossierCardRow(
    item: DotDossier,
    palette: DotPalette,
    onOpen: () -> Unit,
    onSecondaryAction: () -> Unit
) {
    val isProactive = item.isProactiveCard
    val statusState = if (isProactive) "ai-focus" else item.status
    val steps = if (item.artifactKind == "none") emptyList() else item.checklist.orEmpty()
    val doneSteps = steps.count { it.checked }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, if (isProactive) palette.proactiveBorder else palette.borderStrong),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DotPulseIndicator(state = statusState, size = 6.dp, palette = palette)
                Text(
                    text = item.dossierStatusLabel,
                    style = dotBodyStyle(size = 11.sp, color = palette.statusColor(statusState), weight = FontWeight.Medium)
                )
                Text("·", style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                Text(
                    text = item.editorialWorkspaceTitle,
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!item.relativeTime.isNullOrBlank()) {
                    Text(item.relativeTime, style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                }
            }

            Text(
                text = item.title,
                style = dotEditorialTextStyle(size = 17.sp, color = palette.inkPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val preview = item.whyHere?.takeIf { it.isNotBlank() } ?: item.summary
            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val meta = when {
                    item.realMarkdown != null -> "${item.artifactWordCount ?: item.realMarkdown!!.length} 字成稿"
                    steps.isNotEmpty() -> "$doneSteps/${steps.size} 步清单"
                    else -> "同源对话"
                }
                Text(meta, style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                Spacer(Modifier.weight(1f))
                DotSecondaryCapsule(
                    title = if (item.realMarkdown != null) "读成稿" else "办妥",
                    palette = palette,
                    onClick = onSecondaryAction
                )
            }
        }
    }
}

@Composable
private fun ArchivedDossierRow(
    item: DotDossier,
    palette: DotPalette,
    onOpenReader: () -> Unit,
    onReopen: () -> Unit
) {
    Surface(
        onClick = onOpenReader,
        shape = RoundedCornerShape(14.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DotIconCheck(tint = palette.statusDone, size = 13.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.title,
                    style = dotBodyStyle(size = 13.5.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.editorialWorkspaceTitle}${if (!item.relativeTime.isNullOrBlank()) " · ${item.relativeTime}" else ""}",
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                )
            }
            DotLinkButton(title = "恢复", palette = palette, onClick = onReopen)
        }
    }
}

// MARK: - Pending Desktop Tool Approval & Question Controls

@Composable
fun DesktopPendingInputSection(
    store: DotStoreViewModel,
    inputs: List<DotPendingDesktopInput>,
    palette: DotPalette,
    showOpenSessionLink: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        inputs.forEach { input ->
            DesktopPendingInputCard(
                store = store,
                input = input,
                palette = palette,
                showOpenSessionLink = showOpenSessionLink
            )
        }
    }
}

@Composable
private fun DesktopPendingInputCard(
    store: DotStoreViewModel,
    input: DotPendingDesktopInput,
    palette: DotPalette,
    showOpenSessionLink: Boolean
) {
    val uiState by store.uiState.collectAsState()
    val isBusy = input.id in uiState.busyDesktopControlIds
    val selectedByQuestion = remember(input.id) { mutableStateMapOf<String, Set<String>>() }
    val customByQuestion = remember(input.id) { mutableStateMapOf<String, String>() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.cardFront,
        border = BorderStroke(1.2.dp, palette.statusWait.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DotPulseIndicator(state = "wait", size = 6.dp, palette = palette)
                Text(
                    text = if (input.isQuestion) "电脑会话提问 · ${input.workspaceTitle}" else "电脑会话待审批 · ${input.workspaceTitle}",
                    style = dotBodyStyle(size = 11.5.sp, color = palette.statusWait, weight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (showOpenSessionLink) {
                    val target = uiState.snapshot.dossiers.firstOrNull { it.id == input.sessionId }
                    if (target != null) {
                        DotLinkButton(
                            title = "看会话 ›",
                            palette = palette,
                            color = palette.inkTertiary,
                            onClick = { store.openNavigationDossier(target) }
                        )
                    }
                }
            }

            Text(
                text = input.sessionTitle,
                style = dotEditorialTextStyle(size = 16.sp, color = palette.inkPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val cleanTool = input.toolName?.trim().orEmpty()
            if (cleanTool.isNotEmpty() && !input.summary.contains(cleanTool, ignoreCase = true)) {
                Surface(
                    shape = CircleShape,
                    color = palette.subtleFill
                ) {
                    Text(
                        text = "工具：$cleanTool",
                        style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (input.summary.isNotBlank()) {
                Text(
                    text = input.summary,
                    style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 18.sp)
                )
            }

            if (input.isQuestion) {
                val questions = input.questions.ifEmpty {
                    listOf(
                        DotDesktopQuestion(
                            id = input.callId ?: "q1",
                            prompt = input.summary.ifBlank { "请回复电脑会话的提问" }
                        )
                    )
                }
                questions.forEach { q ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (questions.size > 1 || q.prompt != input.summary) {
                            Text(
                                text = q.prompt,
                                style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                            )
                        }
                        if (q.options.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                q.options.forEach { opt ->
                                    val picked = selectedByQuestion[q.id]?.contains(opt.id) == true
                                    Surface(
                                        onClick = {
                                            val cur = selectedByQuestion[q.id].orEmpty()
                                            selectedByQuestion[q.id] = if (q.multiple) {
                                                if (picked) cur - opt.id else cur + opt.id
                                            } else {
                                                if (picked) emptySet() else setOf(opt.id)
                                            }
                                        },
                                        shape = CircleShape,
                                        color = if (picked) palette.capsuleBg else palette.card,
                                        border = BorderStroke(1.dp, if (picked) palette.capsuleBg else palette.borderStrong)
                                    ) {
                                        Text(
                                            text = opt.label,
                                            style = dotBodyStyle(
                                                size = 12.5.sp,
                                                color = if (picked) palette.capsuleText else palette.inkPrimary,
                                                weight = if (picked) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (q.allowCustom) {
                            val valText = customByQuestion[q.id].orEmpty()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.card)
                                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                BasicTextField(
                                    value = valText,
                                    onValueChange = { customByQuestion[q.id] = it },
                                    cursorBrush = SolidColor(palette.inkPrimary),
                                    textStyle = dotBodyStyle(size = 13.sp, color = palette.inkPrimary),
                                    modifier = Modifier.fillMaxWidth(),
                                    decorationBox = { inner ->
                                        if (valText.isEmpty()) {
                                            Text("或输入补充说明…", style = dotBodyStyle(size = 12.5.sp, color = palette.inkGhost))
                                        }
                                        inner()
                                    }
                                )
                            }
                        }
                    }
                }

                DotPrimaryCapsule(
                    title = if (isBusy) "发送中…" else "提交回答",
                    enabled = !isBusy,
                    palette = palette,
                    onClick = {
                        val payload = questions.map { q ->
                            val sel = selectedByQuestion[q.id]?.toList().orEmpty()
                            val custom = customByQuestion[q.id]?.trim()?.takeIf { it.isNotEmpty() }
                            DotDesktopQuestionAnswer(id = q.id, selected = sel, custom = custom)
                        }
                        store.answerDesktopQuestion(input, payload)
                    }
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DotPrimaryCapsule(
                        title = if (isBusy) "提交中…" else "允许一次",
                        enabled = !isBusy,
                        palette = palette,
                        onClick = { store.respondToDesktopApproval(input, approve = true) }
                    )
                    DotSecondaryCapsule(
                        title = "拒绝",
                        enabled = !isBusy,
                        palette = palette,
                        onClick = { store.respondToDesktopApproval(input, approve = false) }
                    )
                }
            }
        }
    }
}

// MARK: - New Desktop Session Dialog

@Composable
private fun NewDesktopSessionDialog(
    store: DotStoreViewModel,
    palette: DotPalette,
    initialWorkspace: String? = null,
    onDismiss: () -> Unit
) {
    val uiState by store.uiState.collectAsState()
    val workspaces = uiState.snapshot.authorizedWorkspaces
    var selectedWorkspace by remember(workspaces, initialWorkspace) {
        mutableStateOf(initialWorkspace?.takeIf { it.isNotBlank() } ?: workspaces.firstOrNull()?.label.orEmpty())
    }
    var prompt by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DotClearDialogDim()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "发起电脑工作会话",
                        style = dotEditorialTextStyle(size = 20.sp, color = palette.inkPrimary),
                        modifier = Modifier.weight(1f)
                    )
                    DotLinkButton(title = "关闭", palette = palette, onClick = onDismiss)
                }

                Text(
                    text = "选择电脑上已授权的工作区，直接新建一条桌面与手机实时同源的工作会话。",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary, lineHeight = 19.sp)
                )

                if (workspaces.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("目标工作区", style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            workspaces.forEach { ws ->
                                val active = (selectedWorkspace.ifEmpty { workspaces.first().label }) == ws.label
                                Surface(
                                    onClick = { selectedWorkspace = ws.label },
                                    shape = CircleShape,
                                    color = if (active) palette.capsuleBg else palette.card,
                                    border = BorderStroke(1.dp, if (active) palette.capsuleBg else palette.borderStrong)
                                ) {
                                    Text(
                                        text = ws.label,
                                        style = dotBodyStyle(
                                            size = 12.5.sp,
                                            color = if (active) palette.capsuleText else palette.inkPrimary,
                                            weight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardFront)
                        .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    BasicTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        cursorBrush = SolidColor(palette.inkPrimary),
                        textStyle = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 21.sp),
                        modifier = Modifier.fillMaxSize(),
                        decorationBox = { inner ->
                            if (prompt.isEmpty()) {
                                Text("交代电脑端要开始的事，例如：梳理本周发版变更…", style = dotBodyStyle(size = 13.5.sp, color = palette.inkGhost))
                            }
                            inner()
                        }
                    )
                }

                DotPrimaryCapsule(
                    title = if (uiState.isBusy) "正在发起…" else "在电脑端开启会话",
                    enabled = prompt.trim().isNotEmpty() && !uiState.isBusy,
                    palette = palette,
                    onClick = {
                        val target = selectedWorkspace.takeIf { it.isNotBlank() }
                        store.createDirectDesktopSession(target, prompt.trim()) {
                            onDismiss()
                        }
                        onDismiss()
                    }
                )
            }
        }
    }
}

// MARK: - Session Detail Dialog

@Composable
fun SessionDetailDialog(
    dossier: DotDossier,
    store: DotStoreViewModel,
    palette: DotPalette,
    onDismiss: () -> Unit
) {
    val uiState by store.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val current = store.sessionDossier(dossier.id) ?: dossier
    val messages = store.sessionMessages(dossier.id)
    val liveStream = uiState.sessionStreams[dossier.id]
    val sessionError = uiState.sessionErrors[dossier.id]
    val pendingForSession = uiState.snapshot.pendingInputs.filter { it.sessionId == current.id }

    var inputText by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<DotOutgoingAttachment>>(emptyList()) }
    var showChecklist by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val att = withContext(Dispatchers.IO) {
                    DotImageCompressor.compressFromUri(context, uri)
                }
                if (att != null) {
                    pendingAttachments = (pendingAttachments + att).take(3)
                } else {
                    store.showStatusHint("读取图片失败")
                }
            }
        }
    }

    LaunchedEffect(dossier.id) {
        store.loadSession(dossier.id)
    }

    LaunchedEffect(messages.size, liveStream?.text) {
        if (messages.isNotEmpty() || liveStream != null) {
            val targetIdx = (messages.size + if (liveStream != null) 1 else 0).coerceAtLeast(1) - 1
            listState.animateScrollToItem(targetIdx)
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
            // Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = palette.subtleFill
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            DotIconBack(tint = palette.inkPrimary, size = 14.dp)
                            Text("返回", style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary))
                        }
                    }

                    DotPulseIndicator(state = current.dossierDotState, size = 6.dp, palette = palette)
                    Text(
                        text = "${current.dossierStatusLabel} · ${current.editorialWorkspaceTitle}",
                        style = dotBodyStyle(size = 11.5.sp, color = palette.inkSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (current.realMarkdown != null) {
                        DotSecondaryCapsule(
                            title = "读成稿",
                            palette = palette,
                            onClick = { store.openReaderDossier(current) }
                        )
                    }
                    if (current.isLiveRunning == true || current.status == "run") {
                        DotSecondaryCapsule(
                            title = "停下",
                            palette = palette,
                            onClick = { store.interruptSession(current) }
                        )
                    } else if (!current.isArchivedSession) {
                        DotSecondaryCapsule(
                            title = "办妥",
                            palette = palette,
                            onClick = { store.completeDossier(current) }
                        )
                    } else {
                        DotSecondaryCapsule(
                            title = "恢复",
                            palette = palette,
                            onClick = { store.reopenDossier(current) }
                        )
                    }
                }

                Text(
                    text = current.title,
                    style = dotEditorialTextStyle(size = 19.sp, color = palette.inkPrimary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val steps = if (current.artifactKind == "none") emptyList() else current.checklist.orEmpty()
                if (steps.isNotEmpty()) {
                    val doneCount = steps.count { it.checked }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.subtleFill)
                            .clickable { showChecklist = !showChecklist }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "推进清单 · $doneCount/${steps.size}",
                                style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
                                modifier = Modifier.weight(1f)
                            )
                            if (showChecklist) DotIconChevronDown(palette.inkTertiary, 12.dp)
                            else DotIconChevronRight(palette.inkTertiary, 12.dp)
                        }
                        AnimatedVisibility(visible = showChecklist) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                steps.forEach { st ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        if (st.isInProgress) {
                                            DotPulseIndicator(state = "run", size = 5.dp, palette = palette)
                                        } else if (st.checked) {
                                            DotIconCheck(tint = palette.statusDone, size = 11.dp)
                                        } else {
                                            DotIconOutlineCircle(tint = palette.inkTertiary, size = 11.dp)
                                        }
                                        Text(
                                            text = st.text,
                                            style = dotBodyStyle(
                                                size = 12.sp,
                                                color = if (st.checked) palette.inkTertiary else palette.inkPrimary
                                            ).copy(textDecoration = if (st.checked) TextDecoration.LineThrough else null)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.hairline)

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (pendingForSession.isNotEmpty()) {
                    item(key = "pending-controls") {
                        DesktopPendingInputSection(
                            store = store,
                            inputs = pendingForSession,
                            palette = palette,
                            showOpenSessionLink = false
                        )
                    }
                }

                if (messages.isEmpty() && liveStream == null) {
                    item(key = "empty-msg") {
                        Text(
                            text = current.summary.ifBlank { "这条工作会话已准备就绪，可以直接补充指令。" },
                            style = dotBodyStyle(size = 13.5.sp, color = palette.inkSecondary, lineHeight = 20.sp)
                        )
                    }
                } else {
                    items(messages, key = { it.id }) { msg ->
                        DotConversationMessageRow(
                            message = msg,
                            dossierId = current.id,
                            store = store,
                            palette = palette
                        )
                    }
                }

                if (liveStream != null) {
                    item(key = "live-stream") {
                        DotStreamingMessageRow(
                            live = liveStream,
                            dossierId = current.id,
                            store = store,
                            palette = palette
                        )
                    }
                }
            }

            if (!sessionError.isNullOrBlank()) {
                Text(
                    text = sessionError,
                    style = dotBodyStyle(size = 12.sp, color = palette.statusOverdue),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                )
            }

            if (!current.isArchivedSession) {
                HorizontalDivider(color = palette.hairline)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.canvas)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.cardFront)
                                .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(20.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                cursorBrush = SolidColor(palette.inkPrimary),
                                textStyle = dotBodyStyle(size = 14.sp, color = palette.inkPrimary),
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (inputText.isEmpty()) {
                                        Text("在这条会话里继续补充…", style = dotBodyStyle(size = 13.5.sp, color = palette.inkGhost))
                                    }
                                    inner()
                                }
                            )
                        }

                        val canSend = (inputText.trim().isNotEmpty() || pendingAttachments.isNotEmpty()) && liveStream == null
                        Surface(
                            onClick = {
                                if (!canSend) return@Surface
                                val txt = inputText.trim()
                                val atts = pendingAttachments
                                inputText = ""
                                pendingAttachments = emptyList()
                                scope.launch { store.streamInSession(current.id, txt, atts) }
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
}

// MARK: - Deliverable Markdown Reader Dialog

@Composable
fun DeliverableReaderDialog(
    dossier: DotDossier,
    store: DotStoreViewModel,
    palette: DotPalette,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val current = store.sessionDossier(dossier.id) ?: dossier
    val markdown = current.realMarkdown ?: dossier.realMarkdown.orEmpty()
    var copied by remember { mutableStateOf(false) }

    fun copyMarkdown() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(current.title, markdown))
        copied = true
        store.showStatusHint("已复制成稿全文")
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
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "阅读成稿 · ${current.artifactWordCount ?: markdown.length} 字",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary),
                    modifier = Modifier.weight(1f)
                )
                DotLinkButton(title = "关闭", palette = palette, onClick = onDismiss)
            }
            HorizontalDivider(color = palette.hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = current.title,
                    style = dotEditorialTextStyle(size = 22.sp, color = palette.inkPrimary, lineHeight = 30.sp)
                )
                HorizontalDivider(color = palette.hairline)
                DotChatMarkdownView(markdown = markdown, isStreaming = false, palette = palette)
            }

            HorizontalDivider(color = palette.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DotSecondaryCapsule(
                    title = if (copied) "已复制全文" else "复制全文",
                    palette = palette,
                    onClick = { copyMarkdown() }
                )
                if (!current.isArchivedSession) {
                    Spacer(Modifier.width(12.dp))
                    DotPrimaryCapsule(
                        title = "复制并办妥",
                        palette = palette,
                        onClick = {
                            copyMarkdown()
                            store.completeDossier(current)
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun OutputArchiveSection(
    items: List<DotOutputItem>,
    microCards: List<ai.finvo.dot.mobile.core.DotMicroCard>,
    isLoading: Boolean,
    palette: DotPalette,
    onRefresh: () -> Unit,
    onOpenItem: (DotOutputItem) -> Unit,
    onOpenMicroCard: (ai.finvo.dot.mobile.core.DotMicroCard) -> Unit
) {
    var selectedKind by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }

    val filtered = remember(items, selectedKind, searchText) {
        val q = searchText.trim().lowercase()
        items.filter { item ->
            if (selectedKind != null && item.kind != selectedKind) return@filter false
            if (q.isNotEmpty()) {
                val hay = "${item.title}\n${item.summary}\n${item.workspaceTitle}\n${item.excerpt}".lowercase()
                if (!hay.contains(q)) return@filter false
            }
            true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(palette.subtleFill)
                .border(BorderStroke(1.dp, palette.hairline), CircleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = searchText,
                onValueChange = { searchText = it },
                singleLine = true,
                cursorBrush = SolidColor(palette.inkPrimary),
                textStyle = dotBodyStyle(size = 13.sp, color = palette.inkPrimary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (searchText.isEmpty()) {
                        Text("搜索文档、参谋简报或实体活档案…", style = dotBodyStyle(size = 13.sp, color = palette.inkGhost))
                    }
                    inner()
                }
            )
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(null to "全部", "micro_card" to "微卡片", "document" to "文档", "brief" to "简报", "wiki" to "活档案").forEach { (k, label) ->
                val active = selectedKind == k
                Surface(
                    onClick = { selectedKind = k },
                    shape = CircleShape,
                    color = if (active) palette.capsuleBg else palette.card,
                    border = BorderStroke(1.dp, if (active) palette.capsuleBg else palette.hairline)
                ) {
                    Text(
                        text = label,
                        style = dotBodyStyle(
                            size = 11.5.sp,
                            color = if (active) palette.capsuleText else palette.inkSecondary,
                            weight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (selectedKind == "micro_card" || (selectedKind == null && microCards.isNotEmpty())) {
            DotMicroCardsArchiveSection(
                cards = microCards,
                searchText = searchText,
                palette = palette,
                onOpenCard = onOpenMicroCard
            )
        }

        if (selectedKind != "micro_card") {
        if (isLoading && items.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.card,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "正在同步成品与简报归档…",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else if (filtered.isEmpty() && (selectedKind != null || microCards.isEmpty())) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.card,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "还没有可归档阅读的文档、简报或实体档案。",
                        style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary),
                        modifier = Modifier.weight(1f)
                    )
                    DotLinkButton(title = "刷新", palette = palette, onClick = onRefresh)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                filtered.forEach { item ->
                    Surface(
                        onClick = { onOpenItem(item) },
                        shape = RoundedCornerShape(16.dp),
                        color = palette.cardFront,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(shape = CircleShape, color = palette.subtleFill) {
                                    Text(
                                        text = item.kindLabel,
                                        style = dotBodyStyle(
                                            size = 10.5.sp,
                                            color = if (item.kind == "brief") palette.proactiveInk else palette.inkSecondary,
                                            weight = FontWeight.Medium
                                        ),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                                    )
                                }
                                Text(
                                    text = item.workspaceTitle,
                                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${item.wordCount} 字 · ${item.relativeTimeLabel}",
                                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                                )
                            }
                            Text(
                                text = item.title,
                                style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.excerpt.isNotBlank()) {
                                Text(
                                    text = item.excerpt,
                                    style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, lineHeight = 17.sp),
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
    }
}

@Composable
fun OutputReaderDialog(
    item: DotOutputItem,
    store: DotStoreViewModel,
    palette: DotPalette,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uiState by store.uiState.collectAsState()
    val current = uiState.readerOutputItem?.takeIf { it.id == item.id } ?: item
    val markdown = current.markdown ?: current.excerpt.ifBlank { current.summary }
    var copied by remember { mutableStateOf(false) }

    fun copyMarkdown() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(current.title, markdown))
        copied = true
        store.showStatusHint("已复制全文")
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
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${current.kindLabel} · ${current.workspaceTitle} · ${current.wordCount} 字",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary),
                    modifier = Modifier.weight(1f)
                )
                DotLinkButton(title = "关闭", palette = palette, onClick = onDismiss)
            }
            HorizontalDivider(color = palette.hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = current.title,
                    style = dotEditorialTextStyle(size = 22.sp, color = palette.inkPrimary, lineHeight = 30.sp)
                )
                HorizontalDivider(color = palette.hairline)
                if (uiState.isLoadingOutputDetail && current.markdown == null) {
                    Text(
                        text = "正在拉取完整正文…",
                        style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary)
                    )
                }
                DotChatMarkdownView(markdown = markdown, isStreaming = false, palette = palette)
            }

            HorizontalDivider(color = palette.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DotSecondaryCapsule(
                    title = if (copied) "已复制全文" else "复制全文",
                    palette = palette,
                    onClick = { copyMarkdown() }
                )
                Spacer(Modifier.width(12.dp))
                DotPrimaryCapsule(
                    title = "带着这篇继续聊",
                    palette = palette,
                    onClick = { store.continueChatWithOutput(current) }
                )
            }
        }
    }
}
