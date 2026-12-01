package ai.finvo.dot.mobile.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import ai.finvo.dot.mobile.core.DotChatAttachment
import ai.finvo.dot.mobile.core.DotStoreViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DotMediaAttachmentsSection(
    attachments: List<DotChatAttachment>,
    isUser: Boolean,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val images = remember(attachments) { attachments.filter { it.isImage } }
    val richItems = remember(attachments) { attachments.filter { !it.isImage } }

    Column(
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = if (isUser) Modifier.padding(start = 44.dp) else Modifier.fillMaxWidth()
    ) {
        if (images.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                images.forEach { att ->
                    DotZoomableImageAttachment(attachment = att, store = store, palette = palette)
                }
            }
        }
        if (richItems.isNotEmpty()) {
            richItems.forEach { att ->
                when (att.normalizedKind) {
                    "video" -> DotVideoAttachmentCard(attachment = att, store = store, palette = palette)
                    "audio" -> DotAudioAttachmentCard(attachment = att, store = store, palette = palette)
                    "html" -> DotHtmlAttachmentCard(attachment = att, store = store, palette = palette)
                    else -> DotFileAttachmentCard(attachment = att, store = store, palette = palette)
                }
            }
        }
    }
}

@Composable
private fun DotZoomableImageAttachment(
    attachment: DotChatAttachment,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by store.uiState.collectAsState()
    var bytes by remember(attachment.previewUrl, uiState.attachmentCacheVersion) {
        mutableStateOf(store.cachedAttachmentBytes(attachment.previewUrl))
    }
    var loadFailed by remember(attachment.previewUrl) { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }

    LaunchedEffect(attachment.previewUrl) {
        if (bytes == null) {
            val loaded = store.loadAttachmentBytes(attachment)
            if (loaded != null) {
                bytes = loaded
            } else {
                loadFailed = true
            }
        }
    }

    val bitmap = remember(bytes) {
        bytes?.let { raw -> runCatching { BitmapFactory.decodeByteArray(raw, 0, raw.size) }.getOrNull() }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = attachment.resolvedDisplayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 176.dp, height = 132.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(14.dp))
                .clickable { fullScreen = true }
        )
        if (fullScreen) {
            var scale by remember { mutableFloatStateOf(1f) }
            Dialog(
                onDismissRequest = { fullScreen = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { scale = if (scale > 1.2f) 1f else 2.2f }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, _, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 4f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = attachment.resolvedDisplayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer(scaleX = scale, scaleY = scale)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(horizontal = 18.dp, vertical = 20.dp)
                    ) {
                        Surface(
                            onClick = {
                                scope.launch {
                                    val raw = bytes ?: return@launch
                                    val msg = saveBytesToMediaStore(
                                        context = context,
                                        displayName = attachment.resolvedDisplayName,
                                        mimeType = attachment.mimeType,
                                        bucketKind = "image",
                                        bytes = raw
                                    )
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "存相册",
                                style = dotBodyStyle(size = 12.5.sp, color = Color.White, weight = FontWeight.Medium),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        Surface(
                            onClick = {
                                scope.launch {
                                    val file = store.downloadAttachmentFile(attachment) ?: run {
                                        val fallbackDir = File(context.cacheDir, "dot_attachments/${attachment.id}")
                                        fallbackDir.mkdirs()
                                        File(fallbackDir, attachment.resolvedDisplayName).apply {
                                            bytes?.let { writeBytes(it) }
                                        }
                                    }
                                    shareAttachmentFile(context, file, attachment.mimeType)
                                }
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "分享",
                                style = dotBodyStyle(size = 12.5.sp, color = Color.White, weight = FontWeight.Medium),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { fullScreen = false },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)
                    ) {
                        DotIconClose(tint = Color.White, size = 18.dp, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }
    } else {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.subtleFill,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.size(width = 160.dp, height = 104.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(10.dp)
            ) {
                DotIconPhoto(tint = palette.inkTertiary, size = 22.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (loadFailed) "图片待联机加载" else "正在加载图片…",
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                )
            }
        }
    }
}

@Composable
private fun DotVideoAttachmentCard(
    attachment: DotChatAttachment,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isDownloading by remember { mutableStateOf(false) }
    var videoFile by remember { mutableStateOf<File?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AttachmentHeaderRow(
                badge = "视频",
                title = attachment.resolvedDisplayName,
                subtitle = listOfNotNull("视频", attachment.formattedSize).joinToString(" · "),
                palette = palette
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DotPrimaryCapsule(
                    title = if (isDownloading) "缓冲中…" else "播放视频",
                    enabled = !isDownloading,
                    palette = palette,
                    onClick = {
                        scope.launch {
                            isDownloading = true
                            errorText = null
                            val downloaded = store.downloadAttachmentFile(attachment)
                            isDownloading = false
                            if (downloaded != null) {
                                videoFile = downloaded
                            } else {
                                errorText = "视频下载失败，请确认电脑在线"
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "存相册",
                    palette = palette,
                    enabled = !isDownloading,
                    onClick = {
                        scope.launch {
                            isDownloading = true
                            val downloaded = store.downloadAttachmentFile(attachment)
                            isDownloading = false
                            if (downloaded != null) {
                                val msg = saveFileToMediaStore(context, downloaded, attachment.resolvedDisplayName, attachment.mimeType, "video")
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } else {
                                errorText = "下载失败"
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "分享",
                    palette = palette,
                    enabled = !isDownloading,
                    onClick = {
                        scope.launch {
                            isDownloading = true
                            val downloaded = store.downloadAttachmentFile(attachment)
                            isDownloading = false
                            if (downloaded != null) {
                                shareAttachmentFile(context, downloaded, attachment.mimeType)
                            } else {
                                errorText = "分享失败"
                            }
                        }
                    }
                )
            }
            errorText?.let {
                Text(it, style = dotBodyStyle(size = 11.5.sp, color = palette.statusOverdue))
            }
        }
    }

    videoFile?.let { file ->
        Dialog(
            onDismissRequest = { videoFile = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(Uri.fromFile(file))
                            setOnPreparedListener { mp ->
                                mp.isLooping = false
                                start()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)
                ) {
                    Surface(
                        onClick = {
                            scope.launch {
                                val msg = saveFileToMediaStore(context, file, attachment.resolvedDisplayName, attachment.mimeType, "video")
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = "存相册",
                            style = dotBodyStyle(size = 12.sp, color = Color.White),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        onClick = { videoFile = null },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.2f)
                    ) {
                        DotIconClose(tint = Color.White, size = 18.dp, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DotAudioAttachmentCard(
    attachment: DotChatAttachment,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(attachment.previewUrl) {
        onDispose {
            runCatching {
                player?.stop()
                player?.release()
            }
            player = null
        }
    }

    LaunchedEffect(isPlaying, player) {
        while (isPlaying && player != null) {
            runCatching {
                val p = player ?: return@LaunchedEffect
                if (p.isPlaying) {
                    positionMs = p.currentPosition
                    durationMs = p.duration.coerceAtLeast(1)
                }
            }
            delay(250L)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AttachmentHeaderRow(
                badge = "音频",
                title = attachment.resolvedDisplayName,
                subtitle = buildString {
                    append(listOfNotNull("音频", attachment.formattedSize).joinToString(" · "))
                    if (durationMs > 0) {
                        append(" · ${formatMs(positionMs)} / ${formatMs(durationMs)}")
                    }
                },
                palette = palette
            )
            if (durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                    color = palette.inkPrimary,
                    trackColor = palette.subtleFill,
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DotPrimaryCapsule(
                    title = when {
                        isLoading -> "载入中…"
                        isPlaying -> "暂停"
                        else -> "播放音频"
                    },
                    enabled = !isLoading,
                    palette = palette,
                    onClick = {
                        val existing = player
                        if (existing != null) {
                            if (isPlaying) {
                                runCatching { existing.pause() }
                                isPlaying = false
                            } else {
                                runCatching { existing.start() }
                                isPlaying = true
                            }
                            return@DotPrimaryCapsule
                        }
                        scope.launch {
                            isLoading = true
                            errorText = null
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file == null) {
                                errorText = "音频加载失败，请确认电脑在线"
                                return@launch
                            }
                            runCatching {
                                val mp = MediaPlayer().apply {
                                    setAudioAttributes(
                                        AudioAttributes.Builder()
                                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .build()
                                    )
                                    setDataSource(file.absolutePath)
                                    prepare()
                                    setOnCompletionListener {
                                        isPlaying = false
                                        positionMs = 0
                                    }
                                    start()
                                }
                                player = mp
                                durationMs = mp.duration.coerceAtLeast(1)
                                isPlaying = true
                            }.onFailure {
                                errorText = "音频格式无法播放，请点保存后用系统播放器打开"
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "保存",
                    palette = palette,
                    enabled = !isLoading,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file != null) {
                                val msg = saveFileToMediaStore(context, file, attachment.resolvedDisplayName, attachment.mimeType, "download")
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } else {
                                errorText = "保存失败"
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "分享",
                    palette = palette,
                    enabled = !isLoading,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file != null) {
                                shareAttachmentFile(context, file, attachment.mimeType)
                            }
                        }
                    }
                )
            }
            errorText?.let {
                Text(it, style = dotBodyStyle(size = 11.5.sp, color = palette.statusOverdue))
            }
        }
    }
}

@Composable
private fun DotHtmlAttachmentCard(
    attachment: DotChatAttachment,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var htmlFile by remember { mutableStateOf<File?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AttachmentHeaderRow(
                badge = "HTML",
                title = attachment.resolvedDisplayName,
                subtitle = listOfNotNull("网页预览", attachment.formattedSize).joinToString(" · "),
                palette = palette
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DotPrimaryCapsule(
                    title = if (isLoading) "载入中…" else "打开预览",
                    enabled = !isLoading,
                    palette = palette,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            errorText = null
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file != null) htmlFile = file else errorText = "加载网页失败"
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "保存",
                    palette = palette,
                    onClick = {
                        scope.launch {
                            val file = store.downloadAttachmentFile(attachment)
                            if (file != null) {
                                val msg = saveFileToMediaStore(context, file, attachment.resolvedDisplayName, attachment.mimeType, "download")
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "分享",
                    palette = palette,
                    onClick = {
                        scope.launch {
                            val file = store.downloadAttachmentFile(attachment)
                            if (file != null) shareAttachmentFile(context, file, attachment.mimeType)
                        }
                    }
                )
            }
            errorText?.let {
                Text(it, style = dotBodyStyle(size = 11.5.sp, color = palette.statusOverdue))
            }
        }
    }

    htmlFile?.let { file ->
        val htmlContent = remember(file.absolutePath) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("<p>无法读取网页内容</p>")
        }
        Dialog(
            onDismissRequest = { htmlFile = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(modifier = Modifier.fillMaxSize().background(palette.canvas)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = attachment.resolvedDisplayName,
                        style = dotBodyStyle(size = 15.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    DotSecondaryCapsule(title = "分享", palette = palette, onClick = {
                        shareAttachmentFile(context, file, attachment.mimeType)
                    })
                    Spacer(Modifier.width(8.dp))
                    DotSecondaryCapsule(title = "关闭", palette = palette, onClick = { htmlFile = null })
                }
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val targetUrl = request?.url ?: return false
                                    if (targetUrl.scheme == "http" || targetUrl.scheme == "https") {
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, targetUrl))
                                        }
                                        return true
                                    }
                                    return false
                                }
                            }
                            loadDataWithBaseURL("about:blank", htmlContent, "text/html", "UTF-8", null)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun DotFileAttachmentCard(
    attachment: DotChatAttachment,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val extLabel = attachment.fileExtension.ifEmpty { "文件" }.uppercase()
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardFront,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AttachmentHeaderRow(
                badge = extLabel.take(5),
                title = attachment.resolvedDisplayName,
                subtitle = listOfNotNull(extLabel, attachment.formattedSize).joinToString(" · "),
                palette = palette
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DotPrimaryCapsule(
                    title = if (isLoading) "载入中…" else "打开预览",
                    enabled = !isLoading,
                    palette = palette,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            errorText = null
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file == null) {
                                errorText = "下载失败，请确认电脑在线"
                                return@launch
                            }
                            openAttachmentWithSystemViewer(context, file, attachment.mimeType)
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "保存下载",
                    palette = palette,
                    enabled = !isLoading,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file != null) {
                                val msg = saveFileToMediaStore(context, file, attachment.resolvedDisplayName, attachment.mimeType, "download")
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } else {
                                errorText = "保存失败"
                            }
                        }
                    }
                )
                DotSecondaryCapsule(
                    title = "分享",
                    palette = palette,
                    enabled = !isLoading,
                    onClick = {
                        scope.launch {
                            isLoading = true
                            val file = store.downloadAttachmentFile(attachment)
                            isLoading = false
                            if (file != null) {
                                shareAttachmentFile(context, file, attachment.mimeType)
                            }
                        }
                    }
                )
            }
            errorText?.let {
                Text(it, style = dotBodyStyle(size = 11.5.sp, color = palette.statusOverdue))
            }
        }
    }
}

@Composable
private fun AttachmentHeaderRow(
    badge: String,
    title: String,
    subtitle: String,
    palette: DotPalette
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = palette.subtleFill
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp)
            ) {
                Text(
                    text = badge,
                    style = dotBodyStyle(size = 10.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold),
                    maxLines = 1
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun attachmentContentUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

private fun openAttachmentWithSystemViewer(context: Context, file: File, mimeType: String) {
    val uri = attachmentContentUri(context, file)
    val cleanMime = mimeType.substringBefore(';').ifBlank { "*/*" }
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, cleanMime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(viewIntent, "打开附件"))
    }.onFailure {
        shareAttachmentFile(context, file, mimeType)
    }
}

private fun shareAttachmentFile(context: Context, file: File, mimeType: String) {
    val uri = attachmentContentUri(context, file)
    val cleanMime = mimeType.substringBefore(';').ifBlank { "*/*" }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = cleanMime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, "分享附件"))
    }
}

private suspend fun saveFileToMediaStore(
    context: Context,
    file: File,
    displayName: String,
    mimeType: String,
    bucketKind: String
): String = withContext(Dispatchers.IO) {
    saveBytesToMediaStore(context, displayName, mimeType, bucketKind, file.readBytes())
}

private suspend fun saveBytesToMediaStore(
    context: Context,
    displayName: String,
    mimeType: String,
    bucketKind: String,
    bytes: ByteArray
): String = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        val dir = File(context.cacheDir, "dot_attachments/export").apply { mkdirs() }
        val outFile = File(dir, displayName).apply { writeBytes(bytes) }
        withContext(Dispatchers.Main) {
            shareAttachmentFile(context, outFile, mimeType)
        }
        return@withContext "已拉起系统分享保存"
    }
    val cleanMime = mimeType.substringBefore(';').ifBlank { "application/octet-stream" }
    val (collection, relativePath) = when (bucketKind) {
        "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES + "/DSH Dot"
        "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES + "/DSH Dot"
        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS + "/DSH Dot"
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, cleanMime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(collection, values) ?: return@withContext "写入系统目录失败"
    runCatching {
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("无法打开目标写入流")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        if (bucketKind == "download") "已保存到「下载/DSH Dot」" else "已保存到相册"
    }.getOrElse {
        resolver.delete(uri, null, null)
        "保存失败: ${it.message ?: "未知错误"}"
    }
}

private fun formatMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
