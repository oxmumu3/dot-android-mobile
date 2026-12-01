package ai.finvo.dot.mobile.system

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.finvo.dot.mobile.MainActivity
import ai.finvo.dot.mobile.core.DotApiClient
import ai.finvo.dot.mobile.core.DotAppearancePreference
import ai.finvo.dot.mobile.core.DotDashboardSnapshot
import ai.finvo.dot.mobile.core.DotLocalKnowledgeIndex
import ai.finvo.dot.mobile.core.DotLocalStorage
import ai.finvo.dot.mobile.core.DotMemoryNote
import ai.finvo.dot.mobile.core.DotOfflineOutboxItem
import ai.finvo.dot.mobile.core.DotOutgoingAttachment
import ai.finvo.dot.mobile.core.DotPendingShareCapture
import ai.finvo.dot.mobile.ui.DotIconClose
import ai.finvo.dot.mobile.ui.DotPrimaryCapsule
import ai.finvo.dot.mobile.ui.DotPulseIndicator
import ai.finvo.dot.mobile.ui.DotSecondaryCapsule
import ai.finvo.dot.mobile.ui.dotBodyStyle
import ai.finvo.dot.mobile.ui.dotEditorialTextStyle
import ai.finvo.dot.mobile.ui.rememberDotPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

class ShareCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val storage = DotLocalStorage(applicationContext)
        val initialText = extractSharedText(intent)
        val sharedImageUri = extractSharedImageUri(intent)

        setContent {
            val palette = rememberDotPalette(DotAppearancePreference.fromRaw(storage.appearanceRaw))
            val scope = rememberCoroutineScope()
            var noteText by remember { mutableStateOf(initialText) }
            var busy by remember { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { if (!busy) finish() }
                    .navigationBarsPadding()
                    .imePadding(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.canvas,
                    border = BorderStroke(1.dp, palette.borderStrong),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DotPulseIndicator(state = "ai-inline", size = 6.dp, palette = palette)
                            Text(
                                text = "记给 DSH Dot",
                                style = dotEditorialTextStyle(size = 19.sp, color = palette.inkPrimary),
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = { if (!busy) finish() },
                                shape = CircleShape,
                                color = palette.subtleFill
                            ) {
                                DotIconClose(tint = palette.inkSecondary, size = 14.dp, modifier = Modifier.padding(7.dp))
                            }
                        }

                        if (sharedImageUri != null) {
                            Surface(
                                shape = CircleShape,
                                color = palette.proactiveSurface,
                                border = BorderStroke(1.dp, palette.proactiveBorder)
                            ) {
                                Text(
                                    text = "已附带 1 张图片，将随笔记一并送达",
                                    style = dotBodyStyle(size = 12.sp, color = palette.proactiveInk, weight = FontWeight.Medium),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp, max = 180.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.cardFront)
                                .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(14.dp))
                                .padding(12.dp)
                        ) {
                            BasicTextField(
                                value = noteText,
                                onValueChange = { noteText = it },
                                cursorBrush = SolidColor(palette.inkPrimary),
                                textStyle = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 20.sp),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (noteText.isEmpty()) {
                                        Text(
                                            text = "补充几句背景、要求或你想记住的重点…",
                                            style = dotBodyStyle(size = 13.5.sp, color = palette.inkGhost)
                                        )
                                    }
                                    inner()
                                }
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DotPrimaryCapsule(
                                title = if (busy) "正在送达…" else "交给参谋处理",
                                enabled = !busy && (noteText.trim().isNotEmpty() || sharedImageUri != null),
                                palette = palette,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val msg = submitCapture(
                                            storage = storage,
                                            text = noteText.trim(),
                                            imageUri = sharedImageUri,
                                            asMemoryOnly = false
                                        )
                                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                            )

                            DotSecondaryCapsule(
                                title = "仅存随手记",
                                enabled = !busy && noteText.trim().isNotEmpty(),
                                palette = palette,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val msg = submitCapture(
                                            storage = storage,
                                            text = noteText.trim(),
                                            imageUri = sharedImageUri,
                                            asMemoryOnly = true
                                        )
                                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun submitCapture(
        storage: DotLocalStorage,
        text: String,
        imageUri: Uri?,
        asMemoryOnly: Boolean
    ): String = withContext(Dispatchers.IO) {
        val attachments: List<DotOutgoingAttachment> = if (imageUri != null) {
            listOfNotNull(DotImageCompressor.compressFromUri(applicationContext, imageUri))
        } else {
            emptyList()
        }
        val cleanText = text.ifEmpty { if (attachments.isNotEmpty()) "分享一张图片给参谋" else "" }
        if (cleanText.isNotEmpty()) {
            runCatching {
                val kb = DotLocalKnowledgeIndex.createAndroid(applicationContext)
                val firstLine = cleanText.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(48) ?: "系统分享摘录"
                kb.upsertDocument(
                    title = firstLine,
                    content = cleanText,
                    sourceKind = "share_capture",
                    tags = listOf("系统分享")
                )
            }
        }
        val conn = storage.loadConnection()
        val api = DotApiClient()

        if (conn != null) {
            val resolved = runCatching { api.resolveReachableEndpoint(conn) }.getOrNull()
            if (resolved != null) {
                val ok = if (asMemoryOnly) {
                    runCatching {
                        val res = api.upsertMemoryItem(
                            baseUrl = resolved.baseUrl,
                            token = conn.token,
                            text = cleanText,
                            category = "note",
                            provenance = "从手机分享页快速记入",
                            sourceKind = "manual"
                        )
                        res.snapshot?.let { storage.saveSnapshot(it) }
                        res.ok
                    }.getOrDefault(false)
                } else {
                    runCatching {
                        val res = api.sendCommand(
                            baseUrl = resolved.baseUrl,
                            token = conn.token,
                            text = cleanText,
                            source = "share_sheet",
                            attachments = attachments.ifEmpty { null }
                        )
                        res.snapshot?.let { storage.saveSnapshot(it) }
                        res.ok
                    }.getOrDefault(false)
                }
                if (ok) {
                    DotTodayAppWidgetProvider.updateAllWidgets(applicationContext)
                    return@withContext if (asMemoryOnly) "已记入 4KB 随手记" else "已交办给电脑端 DSH Dot"
                }
            }
        }

        // Stage 20 P0: When Mac Bridge is offline (or solo) and standalone endpoint is configured,
        // route shared text/links/images directly to Tier 1 Standalone via main chat drawer auto-run.
        val standaloneCfg = storage.loadStandaloneEndpoint()
        val canRouteToStandalone = !asMemoryOnly &&
            standaloneCfg.isConfigured &&
            (conn == null || standaloneCfg.useWhenMacOffline)

        val currentSnap = storage.loadSnapshot() ?: DotDashboardSnapshot.soloDefault()
        val localNote = DotMemoryNote(
            text = cleanText,
            source = "系统分享",
            createdAt = Instant.now().toString(),
            relativeTime = "刚刚"
        )
        storage.saveSnapshot(currentSnap.copy(notes = listOf(localNote) + currentSnap.notes))

        if (canRouteToStandalone) {
            storage.savePendingShareCapture(
                DotPendingShareCapture(
                    text = cleanText,
                    source = "share_sheet",
                    attachments = attachments
                )
            )
            DotTodayAppWidgetProvider.updateAllWidgets(applicationContext)
            withContext(Dispatchers.Main) {
                val launchIntent = Intent(this@ShareCaptureActivity, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse("dotmobile://quick-capture?autorun=1")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(launchIntent) }
            }
            return@withContext if (conn == null) "已转交本机参谋直接处理" else "电脑离线，已由本机参谋接棒处理"
        }

        if (!asMemoryOnly) {
            storage.outbox.enqueue(
                DotOfflineOutboxItem(
                    text = cleanText,
                    source = "share_sheet",
                    attachments = attachments.ifEmpty { null }
                )
            )
        }
        DotTodayAppWidgetProvider.updateAllWidgets(applicationContext)
        if (asMemoryOnly || conn == null) "已保存到本机随手记并记入知识库" else "电脑离线，已入待投递队列"
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val body = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        return listOf(subject, body).filter { it.isNotEmpty() }.distinct().joinToString("\n")
    }

    @Suppress("DEPRECATION")
    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
}
