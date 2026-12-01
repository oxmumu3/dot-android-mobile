package ai.finvo.dot.mobile.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

enum class DotRouteKind(val label: String) {
    LAN("同 Wi-Fi 直连"),
    REMOTE("5G 加密远端隧道"),
    SOLO("本机轻装记事"),
    OFFLINE_QUEUE("离线队列暂存")
}

@Serializable
data class DotRhythmState(
    val mode: String = "normal",
    val morningTime: String = "08:30",
    val delayedMorningTime: String = "09:45",
    val calendarAuthorized: Boolean = false,
    val remindersAuthorized: Boolean = false,
    val healthRhythmEnabled: Boolean = false,
    val focusFilterEnabled: Boolean = false,
    val contextMode: String? = "full_local",
    val collectorAddress: String? = "",
    val interruptLevel: String? = null
)

@Serializable
data class DotCounts(
    val wait: Int = 0,
    val run: Int = 0,
    val done: Int = 0
)

@Serializable
data class DotOnboardingProposal(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val observation: String = "",
    val offer: String = "",
    val requirementLabel: String = "",
    val actionKind: String = "routine",
    val workspaceTitle: String? = null,
    val prompt: String = "",
    val triggerKind: String? = null,
    val timeOfDay: String? = null,
    val scheduleLabel: String? = null,
    val accepted: Boolean = false
)

@Serializable
data class DotWorkstream(
    val id: String = UUID.randomUUID().toString(),
    val workspaceTitle: String = "个人事务",
    val wikiKey: String? = null,
    val summary: String = "",
    val openItems: List<String> = emptyList(),
    val activeSessionCount: Int = 0,
    val waitCount: Int = 0,
    val runCount: Int = 0,
    val totalSessionCount: Int = 0,
    val activeRoutineCount: Int = 0,
    val routineTitles: List<String> = emptyList(),
    val outputCount: Int = 0,
    val updatedAt: String? = null
)

@Serializable
data class DotOutputItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = "document",
    val title: String = "成品文稿",
    val summary: String = "",
    val excerpt: String = "",
    val workspaceTitle: String = "个人事务",
    val sourceId: String = "",
    val wordCount: Int = 0,
    val updatedAt: String = "",
    val hasFullMarkdown: Boolean = true,
    val markdown: String? = null
) {
    val kindLabel: String
        get() = when (kind) {
            "document" -> "文档"
            "brief" -> "简报"
            "wiki" -> "活档案"
            else -> "成品"
        }

    val relativeTimeLabel: String
        get() {
            val trimmed = updatedAt.trim()
            if (trimmed.isEmpty()) return "近期"
            val epochMs = runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
                ?: return "近期"
            val minutes = maxOf(0L, (System.currentTimeMillis() - epochMs) / 60_000L)
            return when {
                minutes < 2L -> "刚刚"
                minutes < 60L -> "${minutes} 分钟前"
                minutes < 1440L -> "${minutes / 60L} 小时前"
                else -> {
                    val zoned = Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault())
                    "${zoned.monthValue}月${zoned.dayOfMonth}日"
                }
            }
        }
}

@Serializable
data class DotOutputArchiveResponse(
    val ok: Boolean = false,
    val totalCount: Int? = null,
    val items: List<DotOutputItem> = emptyList(),
    val error: String? = null
)

@Serializable
data class DotOutputDetailResponse(
    val ok: Boolean = false,
    val item: DotOutputItem? = null,
    val error: String? = null
)

@Serializable
data class DotAcceptProposalResponse(
    val ok: Boolean = false,
    val alreadyAccepted: Boolean? = null,
    val proposal: DotOnboardingProposal? = null,
    val sessionId: String? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
)

object DotColleagueToolSummary {
    data class Result(
        val headline: String,
        val isRunning: Boolean,
        val hasWait: Boolean,
        val stepCount: Int
    )

    fun summarize(steps: List<DotAgentToolStep>): Result {
        if (steps.isEmpty()) return Result("", false, false, 0)
        val runningSteps = steps.filter { it.status == "run" }
        val isRunning = runningSteps.isNotEmpty()
        val hasWait = !isRunning && steps.any { it.status == "wait" || it.status == "waiting" }
        if (isRunning) {
            val active = runningSteps.lastOrNull() ?: steps.last()
            val cleaned = active.label.trim()
            val headline = when {
                cleaned.isEmpty() || cleaned == "在工作区处理" -> "正在本机工作区核查进度…"
                cleaned.endsWith("…") || cleaned.endsWith("...") -> cleaned
                else -> "正在$cleaned…"
            }
            return Result(headline, true, false, steps.size)
        }
        if (hasWait) {
            return Result("有 1 步需你确认后再继续", false, true, steps.size)
        }
        val headline = if (steps.size > 1) "已完成 ${steps.size} 步查证" else "已完成本机核查"
        return Result(headline, false, false, steps.size)
    }
}

@Serializable
data class DotFirstAha(
    val headline: String = "",
    val subheadline: String = "",
    val workspaceCount: Int = 0,
    val workspaceSummary: String = "",
    val activeDossierCount: Int = 0,
    val pendingDecisionTitle: String = "",
    val bullets: List<String> = emptyList(),
    val proposals: List<DotOnboardingProposal> = emptyList()
)

@Serializable
data class DotAgentToolStep(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "",
    val status: String = "run",
    val detail: String? = null
)

@Serializable
data class DotChecklistItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val checked: Boolean = false,
    val status: String? = null
) {
    val isInProgress: Boolean
        get() = !checked && status == "in_progress"
}

@Serializable
data class DotChoiceOption(
    val id: String = "",
    val label: String = "",
    val prompt: String = ""
)

@Serializable
data class DotActionField(
    val label: String = "",
    val value: String = ""
)

@Serializable
data class DotUIWidget(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = "",
    val title: String? = null,
    val subtitle: String? = null,
    val dossierId: String? = null,
    val options: List<DotChoiceOption>? = null,
    val selectedOptionId: String? = null,
    val items: List<DotChecklistItem>? = null,
    val presets: List<DotChoiceOption>? = null,
    val actionId: String? = null,
    val actionType: String? = null,
    val status: String? = null,
    val primaryLabel: String? = null,
    val fields: List<DotActionField>? = null,
    val payload: Map<String, String>? = null,
    val receiptText: String? = null,
    val routineId: String? = null,
    val scheduleLabel: String? = null,
    val nextRunLabel: String? = null,
    val active: Boolean? = null
)

@Serializable
data class DotRoutine(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "动态例行",
    val triggerKind: String = "daily",
    val scheduleLabel: String = "每天",
    val instruction: String = "",
    val notifyWeChat: Boolean = false,
    val active: Boolean = true,
    val lastRunAt: String? = null,
    val lastResultSummary: String? = null,
    val nextRunLabel: String? = null,
    val lastReceipt: String? = null,
    val summary: String? = null
)

@Serializable
data class DotProactivePing(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val dossierId: String? = null,
    val createdAt: String = "",
    val messageId: String? = null
)

@Serializable
data class DotLiveInsight(
    val id: String = "",
    val unread: Boolean = false,
    val category: String = "",
    val title: String = "",
    val eyebrow: String = "",
    val prompt: String? = null,
    val sourceRef: String? = null,
    val suggestedReplies: List<String> = emptyList(),
    val createdAt: String? = null
)

@Serializable
data class DotAdvisorActivity(
    val id: String = "",
    val kind: String = "",
    val label: String = "",
    val startedAt: String? = null
)

@Serializable
data class DotActiveChatRun(
    val requestId: String = "",
    val startedAt: String? = null,
    val label: String = "正在处理…",
    val toolSteps: List<DotAgentToolStep> = emptyList(),
    val textPreview: String? = null
)

@Serializable
data class DotQuietHours(
    val start: String = "22:30",
    val end: String = "08:00"
)

@Serializable
data class DotBackgroundFailureBanner(
    val id: String = "",
    val stage: String = "",
    val stageLabel: String = "",
    val consecutiveFailures: Int = 0,
    val reasonCode: String = "",
    val summary: String = "",
    val hint: String = "",
    val lastFailedAt: String? = null
)

@Serializable
data class DotProactiveSettings(
    val cadence: String = "10m",
    val autoPrebake: Boolean = true,
    val dailyPrebakeCap: Int = 2,
    val dailyPushCap: Int = 10,
    val quietHours: DotQuietHours? = DotQuietHours(),
    val preventIdleSleep: Boolean = true,
    val pushWhenActive: Boolean = false,
    val strictRelayPushPrivacy: Boolean = false
)

@Serializable
data class DotPrebakeTrigger(
    val source: String = "",
    val workspace: String? = null,
    val tokenCost: Int? = null
)

@Serializable
data class DotFocusCard(
    val id: String = "",
    val kind: String? = null,
    val eyebrow: String = "",
    val whyNow: String? = null,
    val title: String = "",
    val summary: String = "",
    val draftSlip: String = "",
    val proactivePrompt: String? = null,
    val primaryActionLabel: String = "查看详情",
    val completeActionLabel: String? = null,
    val secondaryActionLabel: String = "稍后再看",
    val dossierId: String? = null,
    val category: String = "work",
    val status: String = "pending",
    val updatedAt: String? = null,
    val deliverableKind: String? = null,
    val artifactMarkdown: String? = null,
    val artifactWordCount: Int? = null,
    val preferredRunner: String? = null,
    val runnerLabel: String? = null,
    val checklist: List<DotChecklistItem>? = null,
    val widgets: List<DotUIWidget>? = null,
    val origin: String? = null,
    val prebakeTrigger: DotPrebakeTrigger? = null
)

@Serializable
data class DotSecondaryCard(
    val id: String = "",
    val title: String = "",
    val summary: String = "",
    val eyebrow: String = "",
    val dossierId: String? = null,
    val category: String? = null
)

@Serializable
data class DotScheduleItem(
    val id: String = "",
    val timeLabel: String = "",
    val title: String = "",
    val subtitle: String = "",
    val source: String = "device",
    val actionLabel: String? = null,
    val actionPrompt: String? = null,
    val statusBadge: String? = null,
    val linkedDossierId: String? = null,
    val sourceLabel: String? = null,
    val iconCategory: String? = null,
    val isAllDayBirthday: Boolean? = null,
    val groupedNames: List<String>? = null,
    val startTimestamp: Double? = null,
    val endTimestamp: Double? = null
)

@Serializable
data class DotReminderItem(
    val id: String = UUID.randomUUID().toString(),
    val timeLabel: String = "",
    val text: String = "",
    val sourceLabel: String = "随记",
    val done: Boolean = false,
    val eventKitIdentifier: String? = null,
    val iconCategory: String? = null,
    val overdue: Boolean? = null,
    val actionLabel: String? = null,
    val actionPrompt: String? = null,
    val dueTimestamp: Double? = null
)

@Serializable
data class DotTimelineStep(
    val id: String = UUID.randomUUID().toString(),
    val timeLabel: String = "",
    val detail: String = "",
    val state: String = "wait"
)

@Serializable
data class DotDossier(
    val id: String = "",
    val title: String = "",
    val kind: String? = null,
    val whyHere: String? = null,
    val workspaceTitle: String? = null,
    val isLiveRunning: Boolean? = null,
    val status: String = "quiet",
    val statusLabel: String = "跟进中",
    val progress: Double? = null,
    val summary: String = "",
    val draftText: String? = null,
    val category: String? = "work",
    val source: String? = "dot",
    val updatedAt: String? = null,
    val relativeTime: String? = "刚刚",
    val timeline: List<DotTimelineStep> = emptyList(),
    val deliverableKind: String? = null,
    val attachments: List<String>? = null,
    val artifactMarkdown: String? = null,
    val artifactWordCount: Int? = null,
    val preferredRunner: String? = null,
    val runnerLabel: String? = null,
    val checklist: List<DotChecklistItem>? = null,
    val widgets: List<DotUIWidget>? = null,
    val artifactKind: String? = null,
    val archived: Boolean? = null,
    val messages: List<DotChatMessage>? = null,
    val origin: String? = null,
    val prebakeTrigger: DotPrebakeTrigger? = null,
    val sessionChannel: String? = null,
    val microCard: DotMicroCard? = null
) {
    val isArchivedSession: Boolean
        get() = archived == true || (status == "done" && statusLabel in setOf("已办妥", "已办结", "已归档"))

    val isActionableLiveSession: Boolean
        get() = !isArchivedSession && (status == "wait" || status == "stuck" || status == "run" || isLiveRunning == true)

    val isUnreviewedPrebake: Boolean
        get() = origin == "proactive_prebake" && !isArchivedSession

    val isProactiveOutreach: Boolean
        get() = origin == "proactive_outreach" || id.startsWith(PROACTIVE_OUTREACH_PREFIX)

    val isMicroCard: Boolean
        get() = id.startsWith(MICRO_CARD_PREFIX) || microCard != null

    val proactiveOutreachMessageId: String?
        get() {
            if (!isProactiveOutreach) return null
            if (id.startsWith(PROACTIVE_OUTREACH_PREFIX)) {
                return id.removePrefix(PROACTIVE_OUTREACH_PREFIX).ifBlank { source }
            }
            return source
        }

    val isProactiveCard: Boolean
        get() = origin == "proactive_prebake" || isProactiveOutreach

    val dossierDotState: String
        get() = if (isProactiveCard) "ai-focus" else status

    val dossierStatusLabel: String
        get() = when {
            isProactiveOutreach -> "参谋新报"
            isUnreviewedPrebake -> "参谋预办"
            else -> editorialStatusLabel
        }

    val editorialStatusLabel: String
        get() = if (isArchivedSession) "已办妥" else when (status) {
            "wait", "stuck" -> "待你拍板"
            "run" -> "推进中"
            "done" -> if (realMarkdown == null) "跟进中" else "成稿就绪"
            else -> if (statusLabel == "历史会话") "历史会话" else "跟进中"
        }

    val editorialWorkspaceTitle: String
        get() = workspaceTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "个人事务"

    val realMarkdown: String?
        get() = if (artifactKind == null || artifactKind == "doc") {
            artifactMarkdown?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

    companion object {
        const val PROACTIVE_OUTREACH_PREFIX = "outreach-"
        const val MICRO_CARD_PREFIX = "mc-"
        const val STALE_WAIT_MS: Long = 7L * 24L * 60L * 60L * 1000L

        fun parseUpdatedAtEpochMs(raw: String?): Long? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
        }

        fun sortRank(dossier: DotDossier, nowMs: Long = System.currentTimeMillis()): Int {
            if (dossier.origin == "proactive_outreach") return -2
            if (dossier.origin == "proactive_prebake") return -1
            return when (dossier.status) {
                "wait", "stuck" -> {
                    val updatedMs = parseUpdatedAtEpochMs(dossier.updatedAt)
                    if (updatedMs != null && (nowMs - updatedMs) > STALE_WAIT_MS) 2 else 0
                }
                "run" -> 1
                "done" -> 3
                else -> 4
            }
        }

        fun orderedForDisplay(items: List<DotDossier>, nowMs: Long = System.currentTimeMillis()): List<DotDossier> =
            items.sortedWith { lhs, rhs ->
                val lr = sortRank(lhs, nowMs)
                val rr = sortRank(rhs, nowMs)
                if (lr != rr) return@sortedWith lr.compareTo(rr)
                val lt = parseUpdatedAtEpochMs(lhs.updatedAt)
                val rt = parseUpdatedAtEpochMs(rhs.updatedAt)
                if (lt != null && rt != null && lt != rt) return@sortedWith rt.compareTo(lt)
                if (lt != null && rt == null) return@sortedWith -1
                if (lt == null && rt != null) return@sortedWith 1
                rhs.updatedAt.orEmpty().compareTo(lhs.updatedAt.orEmpty())
            }

        fun fromBriefCard(brief: DotBriefCard): DotDossier = DotDossier(
            id = brief.dossierId,
            title = brief.title,
            isLiveRunning = brief.status == "run",
            status = brief.status,
            statusLabel = brief.statusLabel,
            progress = brief.progress,
            summary = brief.summary,
            deliverableKind = brief.deliverableKind,
            artifactWordCount = brief.artifactWordCount,
            preferredRunner = brief.preferredRunner,
            runnerLabel = brief.runnerLabel
        )
    }
}

@Serializable
data class DotMemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val active: Boolean = true,
    val category: String = "note",
    val sourceKind: String = "manual",
    val provenance: String = "",
    val effect: String = "",
    val updatedAt: String? = null,
    val relativeTime: String? = null,
    val quote: String? = null,
    val quoteSource: String? = null,
    val quotedInVerified: Boolean? = null,
    val replacedOld: String? = null,
    val tagBadge: String? = null
)

@Serializable
data class DotConnectorItem(
    val id: String = "",
    val group: String = "",
    val title: String = "",
    val subtitle: String = "",
    val boundaryNote: String = "",
    val connected: Boolean = false,
    val enabled: Boolean = false,
    val statusText: String = "",
    val canToggle: Boolean = false,
    val contextMode: String? = null
)

@Serializable
data class DotMemoryTrait(
    val id: String = "",
    val label: String = "",
    val category: String = "长期偏好",
    val active: Boolean = true,
    val whenToUse: String? = null,
    val source: String? = null,
    val lastVerifiedAt: String? = null,
    val updatedAt: String? = null
)

@Serializable
data class DotMemoryNote(
    val id: String = "",
    val text: String = "",
    val source: String = "随手记",
    val whenToUse: String? = null,
    val lastVerifiedAt: String? = null,
    val createdAt: String? = null,
    val relativeTime: String? = "刚刚"
)

@Serializable
data class DotBriefCard(
    val dossierId: String = "",
    val title: String = "",
    val status: String = "quiet",
    val statusLabel: String = "跟进中",
    val summary: String = "",
    val progress: Double? = null,
    val deliverableKind: String? = null,
    val artifactWordCount: Int? = null,
    val preferredRunner: String? = null,
    val runnerLabel: String? = null
)

@Serializable
data class DotChatAttachment(
    val id: String = "",
    val kind: String = "image",
    val mimeType: String = "image/jpeg",
    val previewUrl: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val displayName: String? = null,
    val sizeBytes: Long? = null,
    val downloadUrl: String? = null,
    val durationSec: Double? = null,
    val sourceTag: String? = null
) {
    val resolvedDisplayName: String
        get() {
            val custom = displayName?.trim().orEmpty()
            if (custom.isNotEmpty()) return custom
            val clean = previewUrl.substringBefore('?')
            val last = clean.substringAfterLast('/')
            return last.ifEmpty { id.ifEmpty { "attachment" } }
        }

    val fileExtension: String
        get() {
            val name = resolvedDisplayName
            val dotIdx = name.lastIndexOf('.')
            if (dotIdx >= 0 && dotIdx < name.length - 1) {
                return name.substring(dotIdx + 1).lowercase()
            }
            val clean = previewUrl.substringBefore('?')
            val urlDot = clean.lastIndexOf('.')
            return if (urlDot >= 0 && urlDot < clean.length - 1) clean.substring(urlDot + 1).lowercase() else ""
        }

    val normalizedKind: String
        get() {
            val k = kind.trim().lowercase()
            if (k in setOf("image", "video", "audio", "html", "pdf", "file")) return k
            val m = mimeType.trim().lowercase()
            if (m.startsWith("image/")) return "image"
            if (m.startsWith("video/")) return "video"
            if (m.startsWith("audio/")) return "audio"
            if (m.startsWith("text/html")) return "html"
            if (m.contains("pdf")) return "pdf"
            return when (fileExtension) {
                "png", "jpg", "jpeg", "webp", "gif", "heic", "svg" -> "image"
                "mp4", "mov", "m4v", "webm" -> "video"
                "mp3", "m4a", "wav", "aac", "ogg", "flac", "opus" -> "audio"
                "html", "htm" -> "html"
                "pdf" -> "pdf"
                else -> "file"
            }
        }

    val isImage: Boolean get() = normalizedKind == "image"
    val isVideo: Boolean get() = normalizedKind == "video"
    val isAudio: Boolean get() = normalizedKind == "audio"
    val isHTML: Boolean get() = normalizedKind == "html"
    val isDocumentPreviewable: Boolean
        get() = normalizedKind == "pdf" || fileExtension in setOf(
            "md", "txt", "csv", "json", "xml", "yaml", "yml", "rtf",
            "docx", "xlsx", "pptx"
        )

    val formattedSize: String?
        get() {
            val bytes = sizeBytes ?: return null
            if (bytes <= 0L) return null
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format(java.util.Locale.US, "%.2f GB", gb)
        }
}

@Serializable
data class DotOutgoingAttachment(
    val kind: String = "image",
    val mimeType: String = "image/jpeg",
    val dataBase64: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val ocrText: String? = null
)

@Serializable
data class DotChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String = "assistant",
    val text: String = "",
    val tier: String? = null,
    val createdAt: String? = null,
    val briefCard: DotBriefCard? = null,
    val toolSteps: List<DotAgentToolStep>? = null,
    val widgets: List<DotUIWidget>? = null,
    val attachments: List<DotChatAttachment>? = null,
    val proactive: Boolean? = null,
    val proactiveTitle: String? = null,
    val proactiveSurface: String? = null,
    val quickReplies: List<String>? = null,
    val unread: Boolean? = null
) {
    val isProactiveCard: Boolean
        get() = role == "assistant" && (proactive == true || tier == "proactive")
}

object DotUnreadElevator {
    fun nextTargetId(
        unreadIds: List<String>,
        allMessageIds: List<String>,
        currentTargetId: String?
    ): String? {
        if (unreadIds.isEmpty()) return null
        val curPos = if (currentTargetId != null) allMessageIds.indexOf(currentTargetId) else -1
        if (curPos < 0) return unreadIds.last()
        val positionById = HashMap<String, Int>(allMessageIds.size)
        for ((idx, id) in allMessageIds.withIndex()) {
            if (id !in positionById) positionById[id] = idx
        }
        val older = unreadIds.lastOrNull { id ->
            val pos = positionById[id] ?: -1
            pos in 0 until curPos
        }
        return older ?: unreadIds.last()
    }

    fun isCardVisibleInViewport(
        minY: Double,
        maxY: Double,
        viewportHeight: Double,
        topObstruction: Double = 0.0
    ): Boolean {
        if (viewportHeight <= 40.0 || maxY <= minY) return false
        val visibleTop = maxOf(0.0, topObstruction)
        val cardHeight = maxY - minY
        val overlap = minOf(maxY, viewportHeight) - maxOf(minY, visibleTop)
        if (overlap <= 0.0) return false
        val requiredOverlap = minOf(maxOf(48.0, cardHeight * 0.55), minOf(150.0, viewportHeight * 0.5))
        return overlap >= requiredOverlap
    }
}

@Serializable
data class DotTierCProposal(
    val originalText: String = "",
    val topicTitle: String = "",
    val prompt: String = ""
)

@Serializable
data class DotWorkspaceOption(
    val id: String = "",
    val label: String = ""
)

@Serializable
data class DotDesktopQuestionOption(
    val id: String = "",
    val label: String = "",
    val description: String? = null
)

@Serializable
data class DotDesktopQuestion(
    val id: String = UUID.randomUUID().toString(),
    val header: String? = null,
    val prompt: String = "",
    val options: List<DotDesktopQuestionOption> = emptyList(),
    val multiple: Boolean = false,
    val allowCustom: Boolean = true
)

@Serializable
data class DotPendingDesktopInput(
    val id: String = UUID.randomUUID().toString(),
    val sessionId: String = "",
    val kind: String = "approval",
    val approvalId: String? = null,
    val callId: String? = null,
    val sessionTitle: String = "桌面工作会话",
    val workspaceTitle: String = "工作区",
    val toolName: String? = null,
    val summary: String = "",
    val askedAt: String? = null,
    val questions: List<DotDesktopQuestion> = emptyList()
) {
    val isQuestion: Boolean get() = kind == "question"
}

@Serializable
data class DotDesktopQuestionAnswer(
    val id: String,
    val selected: List<String>,
    val custom: String? = null
)

@Serializable
data class DotDashboardSnapshot(
    val generatedAt: String = "",
    val deviceName: String = "电脑工作台",
    val dshDetected: Boolean = false,
    val greetingTitle: String = "",
    val rhythmBanner: String = "",
    val spokenBriefingText: String = "",
    val rhythm: DotRhythmState = DotRhythmState(),
    val counts: DotCounts = DotCounts(),
    val firstAha: DotFirstAha = DotFirstAha(),
    val todayFocus: DotFocusCard? = null,
    val secondaryQueue: List<DotSecondaryCard> = emptyList(),
    val scheduleItems: List<DotScheduleItem> = emptyList(),
    val dossiers: List<DotDossier> = emptyList(),
    val traits: List<DotMemoryTrait> = emptyList(),
    val notes: List<DotMemoryNote> = emptyList(),
    val messages: List<DotChatMessage> = emptyList(),
    val routines: List<DotRoutine> = emptyList(),
    val suggestedPrompts: List<String> = emptyList(),
    val latestProactivePing: DotProactivePing? = null,
    val carouselCards: List<DotDossier> = emptyList(),
    val reminders: List<DotReminderItem> = emptyList(),
    val memoryItems: List<DotMemoryItem> = emptyList(),
    val connectors: List<DotConnectorItem> = emptyList(),
    val liveInsight: DotLiveInsight? = null,
    val advisorActivity: DotAdvisorActivity? = null,
    val activeChatRun: DotActiveChatRun? = null,
    val backgroundHealthBanner: DotBackgroundFailureBanner? = null,
    val proactiveSettings: DotProactiveSettings = DotProactiveSettings(),
    val memoryUsageBytes: Int? = null,
    val unreadProactiveCount: Int? = null,
    val pendingInputs: List<DotPendingDesktopInput> = emptyList(),
    val authorizedWorkspaces: List<DotWorkspaceOption> = emptyList(),
    val workstreams: List<DotWorkstream> = emptyList(),
    val recentOutputs: List<DotOutputItem> = emptyList(),
    val microCards: List<DotMicroCard> = emptyList()
) {
    companion object {
        fun soloDefault(): DotDashboardSnapshot {
            val nowIso = Instant.now().toString()
            val macBridge = DotConnectorItem(
                id = "mac_bridge",
                group = "mac_base",
                title = "电脑守护桥",
                subtitle = "连接个人电脑以查看工作会话",
                boundaryNote = "配对后才能访问已授权的内容",
                connected = false,
                enabled = false,
                statusText = "未连接",
                canToggle = false
            )
            return DotDashboardSnapshot(
                generatedAt = nowIso,
                deviceName = "手机本地记事簿",
                dshDetected = false,
                greetingTitle = "你好，先在手机上轻装记事",
                rhythmBanner = "当前在手机上记事。你可以在「连接」页配对电脑工作台。",
                spokenBriefingText = "你好。当前处于手机独立记事模式，你可以随时口述或输入灵感，联上电脑后会自动同步。",
                rhythm = DotRhythmState(),
                counts = DotCounts(),
                firstAha = DotFirstAha(
                    headline = "已开启手机随身记事模式",
                    subheadline = "无需账号即可记录偏好、待办与灵感；回到电脑旁输入 6 位码即可接通完整幕僚台。",
                    workspaceCount = 0,
                    workspaceSummary = "",
                    activeDossierCount = 0,
                    pendingDecisionTitle = "",
                    bullets = listOf(
                        "所有随手记与语音口述均保存在本机安全存储",
                        "支持接入手机日历生成每日简报",
                        "联上电脑后，离线期间交代的事项会自动投递执行"
                    )
                ),
                messages = listOf(
                    DotChatMessage(
                        id = "solo-msg-1",
                        role = "assistant",
                        text = "我先在手机上替你记事。无论是走路时的念头还是截图链接，直接发给我即可；等联上电脑，再替你后台深办。",
                        createdAt = nowIso
                    )
                ),
                suggestedPrompts = listOf(
                    "今天有什么要记一下或先理成清单的？",
                    "以后每天早上 9:30 帮我扫进展推给我",
                    "帮我在日历记个明天下午的日程"
                ),
                connectors = listOf(macBridge)
            )
        }
    }
}

@Serializable
data class DotSavedConnection(
    val deviceName: String,
    val token: String,
    val lanUrl: String? = null,
    val lanUrls: List<String>? = null,
    val remoteUrl: String? = null,
    val rendezvousTopic: String? = null,
    val port: Int = 58471,
    val tailscaleUrl: String? = null,
    val tailscaleUrls: List<String>? = null
) {
    val stableHostId: String
        get() {
            val fp = DotRendezvousCrypto.computeTokenFingerprint(token)
            return fp.ifBlank { deviceName }
        }
}

@Serializable
data class DotHostLiveStatus(
    val hostId: String,
    val deviceName: String,
    val reachable: Boolean = false,
    val routeKind: DotRouteKind = DotRouteKind.OFFLINE_QUEUE,
    val activeBaseUrl: String? = null,
    val pendingApprovalCount: Int = 0,
    val activeRunCount: Int = 0,
    val unreadProactiveCount: Int = 0,
    val lastCheckedAtEpochMs: Long = 0L
)

@Serializable
data class DotMultiHostStorePayload(
    val connections: List<DotSavedConnection> = emptyList(),
    val activeHostId: String? = null,
    val autoFailoverEnabled: Boolean = true
) {
    val activeConnection: DotSavedConnection?
        get() = activeHostId?.let { id -> connections.firstOrNull { it.stableHostId == id } }
            ?: connections.firstOrNull()

    fun upsert(connection: DotSavedConnection, makeActive: Boolean = true): DotMultiHostStorePayload {
        val hid = connection.stableHostId
        val next = connections.toMutableList()
        val idx = next.indexOfFirst { it.stableHostId == hid }
        if (idx >= 0) next[idx] = connection else next.add(connection)
        return copy(
            connections = next,
            activeHostId = if (makeActive || activeHostId == null) hid else activeHostId
        )
    }

    fun remove(hostId: String): DotMultiHostStorePayload {
        val next = connections.filterNot { it.stableHostId == hostId }
        val nextActive = if (activeHostId == hostId) next.firstOrNull()?.stableHostId else activeHostId
        return copy(connections = next, activeHostId = nextActive)
    }

    fun setPrimary(hostId: String): DotMultiHostStorePayload {
        val idx = connections.indexOfFirst { it.stableHostId == hostId }
        if (idx <= 0) return this
        val next = connections.toMutableList()
        val target = next.removeAt(idx)
        next.add(0, target)
        return copy(connections = next)
    }

    fun failoverCandidates(excludingHostId: String): List<DotSavedConnection> =
        connections.filter { it.stableHostId != excludingHostId }
}

@Serializable
data class DotSuperProductivityPublicConfig(
    val configured: Boolean = false,
    val enabled: Boolean = false,
    val baseUrl: String = "http://127.0.0.1:3876",
    val hasToken: Boolean = false,
    val tokenPreview: String? = null,
    val updatedAt: String? = null
)

@Serializable
data class DotSuperProductivityStatus(
    val ok: Boolean = false,
    val config: DotSuperProductivityPublicConfig? = null,
    val reachable: Boolean = false,
    val rendererReady: Boolean = false,
    val authRequired: Boolean = false,
    val todayCount: Int? = null,
    val error: String? = null,
    val probeError: String? = null
)

@Serializable
data class DotEndpointBeaconPayload(
    val v: Int = 1,
    val lanUrl: String? = null,
    val remoteUrl: String? = null,
    val deviceName: String? = null,
    val port: Int? = null,
    val publishedAt: String? = null,
    val issuedAt: String? = null,
    val expiresAt: String? = null,
    val tailscaleUrl: String? = null,
    val tailscaleUrls: List<String>? = null
)

@Serializable
data class DotOfflineOutboxItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val source: String = "offline_outbox",
    val confirmTierC: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val scheduleItemId: String? = null,
    val attachments: List<DotOutgoingAttachment>? = null,
    val replyToMessageId: String? = null
)

@Serializable
data class DotCreateSessionResponse(
    val ok: Boolean = false,
    val queued: Boolean? = null,
    val sessionId: String? = null,
    val dossierId: String? = null,
    val dossier: DotDossier? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
)

@Serializable
data class DotAllSessionsResponse(
    val ok: Boolean = false,
    val totalCount: Int? = null,
    val sessions: List<DotDossier> = emptyList(),
    val error: String? = null
)

data class DotWorkspaceSessionGroup(
    val id: String,
    val workspaceTitle: String,
    val sessions: List<DotDossier>,
    val latestUpdatedAt: String?,
    val latestRelativeTime: String?,
    val waitCount: Int,
    val runCount: Int,
    val activeCount: Int,
    val isFallbackWorkspace: Boolean,
    val defaultExpanded: Boolean,
    val initialVisibleCount: Int
) {
    companion object {
        private fun parseEpochMs(iso: String?): Long? {
            val trimmed = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
        }

        fun group(
            sessions: List<DotDossier>,
            butlerSessionId: String? = null,
            previewLimit: Int = 3
        ): List<DotWorkspaceSessionGroup> {
            val bucketOrder = mutableListOf<String>()
            val buckets = LinkedHashMap<String, MutableList<Pair<Int, DotDossier>>>()

            for ((index, item) in sessions.withIndex()) {
                if (item.id == butlerSessionId || item.id.startsWith("dot-butler-")) continue
                val workspaceName = item.workspaceTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "个人事务"
                if (workspaceName !in buckets) {
                    bucketOrder.add(workspaceName)
                }
                buckets.getOrPut(workspaceName) { mutableListOf() }.add(index to item)
            }

            data class DraftGroup(
                val workspaceTitle: String,
                val sessions: List<DotDossier>,
                val latestUpdatedAt: String?,
                val latestEpochMs: Long?,
                val latestRelativeTime: String?,
                val waitCount: Int,
                val runCount: Int,
                val activeCount: Int,
                val isFallbackWorkspace: Boolean,
                val initialVisibleCount: Int
            )

            val drafts = bucketOrder.mapNotNull { workspaceName ->
                val rawEntries = buckets[workspaceName] ?: return@mapNotNull null
                if (rawEntries.isEmpty()) return@mapNotNull null
                val isFallback = workspaceName == "本机主目录" || workspaceName == "个人事务"
                val sortedEntries = rawEntries.sortedWith { lhs, rhs ->
                    val lhsAct = lhs.second.isActionableLiveSession
                    val rhsAct = rhs.second.isActionableLiveSession
                    if (lhsAct != rhsAct) return@sortedWith if (lhsAct) -1 else 1
                    val lTime = parseEpochMs(lhs.second.updatedAt)
                    val rTime = parseEpochMs(rhs.second.updatedAt)
                    when {
                        lTime != null && rTime != null && lTime != rTime -> return@sortedWith rTime.compareTo(lTime)
                        lTime != null && rTime == null -> return@sortedWith -1
                        lTime == null && rTime != null -> return@sortedWith 1
                    }
                    lhs.first.compareTo(rhs.first)
                }
                val sortedSessions = sortedEntries.map { it.second }

                var latestSession = sortedSessions.firstOrNull()
                var maxTs = parseEpochMs(latestSession?.updatedAt)
                for (candidate in sortedSessions.drop(1)) {
                    val ts = parseEpochMs(candidate.updatedAt)
                    if (ts != null && (maxTs == null || ts > maxTs)) {
                        maxTs = ts
                        latestSession = candidate
                    }
                }

                val waitCount = sortedSessions.count { !it.isArchivedSession && (it.status == "wait" || it.status == "stuck") }
                val runCount = sortedSessions.count {
                    !it.isArchivedSession && it.status != "wait" && it.status != "stuck" &&
                        (it.status == "run" || it.isLiveRunning == true)
                }
                val activeCount = waitCount + runCount
                val visibleCount = minOf(sortedSessions.size, maxOf(previewLimit, activeCount))

                DraftGroup(
                    workspaceTitle = workspaceName,
                    sessions = sortedSessions,
                    latestUpdatedAt = latestSession?.updatedAt,
                    latestEpochMs = maxTs,
                    latestRelativeTime = latestSession?.relativeTime,
                    waitCount = waitCount,
                    runCount = runCount,
                    activeCount = activeCount,
                    isFallbackWorkspace = isFallback,
                    initialVisibleCount = visibleCount
                )
            }

            val sortedDrafts = drafts.sortedWith { lhs, rhs ->
                if (lhs.isFallbackWorkspace != rhs.isFallbackWorkspace) {
                    return@sortedWith if (!lhs.isFallbackWorkspace) -1 else 1
                }
                when {
                    lhs.latestEpochMs != null && rhs.latestEpochMs != null && lhs.latestEpochMs != rhs.latestEpochMs ->
                        return@sortedWith rhs.latestEpochMs.compareTo(lhs.latestEpochMs)
                    lhs.latestEpochMs != null && rhs.latestEpochMs == null -> return@sortedWith -1
                    lhs.latestEpochMs == null && rhs.latestEpochMs != null -> return@sortedWith 1
                }
                lhs.workspaceTitle.compareTo(rhs.workspaceTitle)
            }

            var nonFallbackRank = 0
            return sortedDrafts.map { draft ->
                val expanded = if (draft.isFallbackWorkspace) {
                    false
                } else {
                    val res = nonFallbackRank < 3 || draft.activeCount > 0
                    nonFallbackRank += 1
                    res
                }
                DotWorkspaceSessionGroup(
                    id = draft.workspaceTitle,
                    workspaceTitle = draft.workspaceTitle,
                    sessions = draft.sessions,
                    latestUpdatedAt = draft.latestUpdatedAt,
                    latestRelativeTime = draft.latestRelativeTime,
                    waitCount = draft.waitCount,
                    runCount = draft.runCount,
                    activeCount = draft.activeCount,
                    isFallbackWorkspace = draft.isFallbackWorkspace,
                    defaultExpanded = expanded,
                    initialVisibleCount = draft.initialVisibleCount
                )
            }
        }
    }
}

@Serializable
data class DotPairResponse(
    val ok: Boolean = false,
    val token: String? = null,
    val fingerprint: String? = null,
    val deviceName: String? = null,
    val port: Int? = null,
    val lanUrl: String? = null,
    val lanUrls: List<String>? = null,
    val tailscaleUrl: String? = null,
    val tailscaleUrls: List<String>? = null,
    val remoteUrl: String? = null,
    val rendezvousTopic: String? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
)

@Serializable
data class DotBootstrapResponse(
    val ok: Boolean = false,
    val connection: ConnectionMeta? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
) {
    @Serializable
    data class ConnectionMeta(
        val deviceName: String = "电脑工作台",
        val port: Int = 58471,
        val lanUrl: String? = null,
        val lanUrls: List<String>? = null,
        val tailscaleUrl: String? = null,
        val tailscaleUrls: List<String>? = null,
        val remoteUrl: String? = null,
        val rendezvousTopic: String? = null
    )
}

@Serializable
data class DotActionResponse(
    val ok: Boolean = false,
    val tier: String? = null,
    val reply: String? = null,
    val undoToken: String? = null,
    val undoMessage: String? = null,
    val briefCard: DotBriefCard? = null,
    val tierCProposal: DotTierCProposal? = null,
    val toolSteps: List<DotAgentToolStep>? = null,
    val widgets: List<DotUIWidget>? = null,
    val status: String? = null,
    val receiptText: String? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val sessionId: String? = null,
    val dossier: DotDossier? = null,
    val messages: List<DotChatMessage>? = null,
    val reminder: DotReminderItem? = null,
    val connectors: List<DotConnectorItem>? = null,
    val enabledCount: Int? = null,
    val totalCount: Int? = null,
    val contextMode: String? = null,
    val mountedWorkspaces: List<String>? = null,
    val error: String? = null
)

@Serializable
data class DotSessionResponse(
    val ok: Boolean = false,
    val dossier: DotDossier? = null,
    val messages: List<DotChatMessage>? = null,
    val error: String? = null
) {
    val resolvedMessages: List<DotChatMessage>
        get() = messages ?: dossier?.messages.orEmpty()
}

@Serializable
data class DotConnectorsResponse(
    val ok: Boolean = false,
    val connectors: List<DotConnectorItem> = emptyList(),
    val enabledCount: Int? = null,
    val totalCount: Int? = null,
    val contextMode: String? = null,
    val mountedWorkspaces: List<String>? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
)

// MARK: - Stage 17 Declarative Personal Micro-Cards

@Serializable
data class DotMicroCardMetricItem(
    val value: String = "—",
    val label: String = "",
    val delta: String = "",
    val tone: String = "neutral"
)

@Serializable
data class DotMicroCardStatusRow(
    val dot: String = "quiet",
    val name: String = "",
    val value: String = "—"
)

@Serializable
data class DotMicroCardProgressBar(
    val name: String = "",
    val pct: Double = 0.0,
    val label: String = ""
)

@Serializable
data class DotMicroCardBlock(
    val id: String = UUID.randomUUID().toString(),
    val type: String = "status_list",
    val label: String = "",
    val items: List<DotMicroCardMetricItem>? = null,
    val points: List<Double>? = null,
    val labels: List<String>? = null,
    val caption: String? = null,
    val rows: List<DotMicroCardStatusRow>? = null,
    val bars: List<DotMicroCardProgressBar>? = null
)

@Serializable
data class DotMicroCard(
    val id: String,
    val title: String = "个人微卡片",
    val sourceSummary: String = "本机只读数据源",
    val cadenceLabel: String = "按日程刷新",
    val updatedAt: String? = null,
    val updatedLabel: String = "待刷新",
    val status: String = "active",
    val pinnedToToday: Boolean = false,
    val collectorKind: String = "static_snapshot",
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val blocks: List<DotMicroCardBlock> = emptyList(),
    val shareSummary: String = ""
) {
    val isPending: Boolean get() = status == "pending"
    val isActive: Boolean get() = status == "active"
    val isPaused: Boolean get() = status == "paused"
}

@Serializable
data class DotMicroCardListResponse(
    val ok: Boolean = true,
    val maxPinnedToToday: Int = 2,
    val cards: List<DotMicroCard> = emptyList()
)

@Serializable
data class DotMicroCardMutationResponse(
    val ok: Boolean = true,
    val error: String? = null,
    val card: DotMicroCard? = null,
    val cards: List<DotMicroCard>? = null,
    val widget: DotUIWidget? = null,
    val snapshot: DotDashboardSnapshot? = null
)
