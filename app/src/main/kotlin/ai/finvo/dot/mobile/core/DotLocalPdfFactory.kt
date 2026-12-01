package ai.finvo.dot.mobile.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import ai.finvo.dot.mobile.R
import java.io.File
import java.io.FileOutputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class DotExportedPdfResult(
    val file: File,
    val fileName: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val attachment: DotChatAttachment
)

object DotLocalPdfFactory {
    const val PDF_SUBDIR = "dot_local_pdfs"
    const val LOCAL_PDF_URI_PREFIX = "local-pdf://"

    // Xuan-Paper Warm Palette
    const val COLOR_XUAN_BG = 0xFFFAF8F3.toInt()
    const val COLOR_INK_PRIMARY = 0xFF1F1D1A.toInt()
    const val COLOR_INK_SECONDARY = 0xFF5A544B.toInt()
    const val COLOR_INK_MUTED = 0xFF8B8378.toInt()
    const val COLOR_ACCENT_SEAL = 0xFF9A5A3A.toInt()
    const val COLOR_HAIRLINE = 0xFFE3DDD1.toInt()
    const val COLOR_CALLOUT_BG = 0xFFF2EDE3.toInt()

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 48f
    private const val MARGIN_TOP = 54f
    private const val MARGIN_BOTTOM = 58f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 96

    fun sanitizePdfFileName(rawTitle: String, fallbackStamp: String? = null): String {
        val cleaned = rawTitle
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_")
            .replace("..", "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.')
            .take(48)
        val stem = cleaned.ifEmpty { "Dot_成稿_${fallbackStamp ?: UUID.randomUUID().toString().take(6)}" }
        return if (stem.lowercase(Locale.ROOT).endsWith(".pdf")) stem else "$stem.pdf"
    }

    fun stripInlineMarkdown(raw: String): String {
        return raw
            .replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1 ($2)")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("__([^_]+)__"), "$1")
            .replace(Regex("\\*([^*]+)\\*"), "$1")
            .replace(Regex("`([^`]+)`"), "$1")
            .trim()
    }

    fun resolveLocalPdfFile(filesDir: File, previewUrl: String): File? {
        if (!previewUrl.startsWith(LOCAL_PDF_URI_PREFIX)) return null
        val fileName = previewUrl.removePrefix(LOCAL_PDF_URI_PREFIX).trim()
        if (fileName.isEmpty() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
            return null
        }
        val file = File(File(filesDir, PDF_SUBDIR), fileName)
        return if (file.exists() && file.isFile && file.length() > 0L) file else null
    }

    fun exportMarkdownToPdf(
        context: Context,
        title: String,
        markdown: String,
        subtitle: String? = null
    ): Result<DotExportedPdfResult> {
        val cleanTitle = title.trim().ifEmpty { "DSH Dot 文稿" }.take(120)
        val cleanMd = markdown.trim()
        if (cleanMd.isEmpty()) {
            return Result.failure(IllegalArgumentException("导出内容不能为空"))
        }

        return runCatching {
            val serifTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.dot_editorial_serif_regular)
            }.getOrNull() ?: Typeface.SERIF
            val serifBold = Typeface.create(serifTypeface, Typeface.BOLD)
            val bodyTypeface = Typeface.SANS_SERIF

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_PRIMARY
                textSize = 20f
                typeface = serifBold
            }
            val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_MUTED
                textSize = 9.5f
                typeface = bodyTypeface
            }
            val h1Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_PRIMARY
                textSize = 15.5f
                typeface = serifBold
            }
            val h2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_PRIMARY
                textSize = 13.5f
                typeface = serifBold
            }
            val h3Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_SECONDARY
                textSize = 12f
                typeface = serifBold
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_PRIMARY
                textSize = 10.8f
                typeface = bodyTypeface
            }
            val secondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_SECONDARY
                textSize = 10.2f
                typeface = bodyTypeface
            }
            val bgPaint = Paint().apply { color = COLOR_XUAN_BG; style = Paint.Style.FILL }
            val boxBgPaint = Paint().apply { color = COLOR_CALLOUT_BG; style = Paint.Style.FILL }
            val accentPaint = Paint().apply { color = COLOR_ACCENT_SEAL; style = Paint.Style.FILL }
            val hairlinePaint = Paint().apply { color = COLOR_HAIRLINE; strokeWidth = 0.8f }

            val document = PdfDocument()
            var pageNumber = 0
            var currentPage: PdfDocument.Page? = null
            var canvas: Canvas? = null
            var cursorY = MARGIN_TOP
            val maxContentBottom = PAGE_HEIGHT - MARGIN_BOTTOM

            fun finishCurrentPage() {
                val p = currentPage ?: return
                val c = canvas ?: return
                val footerY = PAGE_HEIGHT - 32f
                c.drawLine(MARGIN_X, footerY - 12f, PAGE_WIDTH - MARGIN_X, footerY - 12f, hairlinePaint)
                c.drawText("DSH Dot · 宣纸成稿", MARGIN_X, footerY, metaPaint)
                val pageLabel = "第 $pageNumber 页"
                val lw = metaPaint.measureText(pageLabel)
                c.drawText(pageLabel, PAGE_WIDTH - MARGIN_X - lw, footerY, metaPaint)
                document.finishPage(p)
                currentPage = null
                canvas = null
            }

            fun startNewPage() {
                finishCurrentPage()
                pageNumber += 1
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val page = document.startPage(pageInfo)
                currentPage = page
                canvas = page.canvas.also { c ->
                    c.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), bgPaint)
                }
                cursorY = MARGIN_TOP
            }

            fun buildLayout(text: String, paint: TextPaint, width: Int, lineMult: Float = 1.48f): StaticLayout {
                return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(80))
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, lineMult)
                    .setIncludePad(false)
                    .build()
            }

            fun ensureSpace(neededHeight: Float) {
                if (currentPage == null) {
                    startNewPage()
                } else if (cursorY + neededHeight > maxContentBottom && cursorY > MARGIN_TOP + 4f) {
                    startNewPage()
                }
            }

            fun drawStaticLayoutPaginated(
                text: String,
                paint: TextPaint,
                leftX: Float,
                width: Int,
                lineMult: Float = 1.48f,
                spaceAfter: Float = 8f
            ) {
                val layout = buildLayout(text, paint, width, lineMult)
                if (cursorY + layout.height <= maxContentBottom) {
                    val c = canvas ?: return
                    c.save()
                    c.translate(leftX, cursorY)
                    layout.draw(c)
                    c.restore()
                    cursorY += layout.height + spaceAfter
                    return
                }
                // Split cleanly line-by-line across pages
                var lineStart = 0
                while (lineStart < layout.lineCount) {
                    ensureSpace(24f)
                    val available = maxContentBottom - cursorY
                    var lineEnd = lineStart
                    var accHeight = 0f
                    while (lineEnd < layout.lineCount) {
                        val lh = (layout.getLineBottom(lineEnd) - layout.getLineTop(lineEnd)).toFloat()
                        if (lineEnd > lineStart && accHeight + lh > available) break
                        accHeight += lh
                        lineEnd += 1
                    }
                    val startChar = layout.getLineStart(lineStart)
                    val endChar = layout.getLineEnd(lineEnd - 1)
                    val chunk = text.substring(startChar, endChar).trimEnd('\n')
                    if (chunk.isNotEmpty()) {
                        val subLayout = buildLayout(chunk, paint, width, lineMult)
                        val c = canvas ?: break
                        c.save()
                        c.translate(leftX, cursorY)
                        subLayout.draw(c)
                        c.restore()
                        cursorY += subLayout.height
                    }
                    lineStart = lineEnd
                    if (lineStart < layout.lineCount) startNewPage()
                }
                cursorY += spaceAfter
            }

            startNewPage()

            // Document Header
            val titleLayout = buildLayout(cleanTitle, titlePaint, CONTENT_WIDTH, 1.3f)
            canvas?.let { c ->
                c.save()
                c.translate(MARGIN_X, cursorY)
                titleLayout.draw(c)
                c.restore()
            }
            cursorY += titleLayout.height + 6f

            val dateStr = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.CHINA).format(ZonedDateTime.now())
            val metaLine = listOfNotNull(subtitle?.trim()?.takeIf { it.isNotEmpty() }, dateStr).joinToString(" · ")
            canvas?.drawText(metaLine, MARGIN_X, cursorY + 9f, metaPaint)
            cursorY += 18f
            canvas?.drawLine(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY, hairlinePaint)
            cursorY += 16f

            val blocks = DotChatMarkdownParser.parseBlocks(cleanMd, isStreaming = false)
            for (block in blocks) {
                when (block) {
                    is DotChatMarkdownBlock.Heading -> {
                        val paint = when (block.level) {
                            1 -> h1Paint
                            2 -> h2Paint
                            else -> h3Paint
                        }
                        val clean = stripInlineMarkdown(block.text)
                        val hLayout = buildLayout(clean, paint, CONTENT_WIDTH, 1.32f)
                        cursorY += if (cursorY > MARGIN_TOP + 6f) 6f else 0f
                        ensureSpace(hLayout.height + 28f)
                        drawStaticLayoutPaginated(clean, paint, MARGIN_X, CONTENT_WIDTH, 1.32f, 6f)
                    }
                    is DotChatMarkdownBlock.Paragraph -> {
                        val clean = stripInlineMarkdown(block.text)
                        if (clean.isNotEmpty()) {
                            drawStaticLayoutPaginated(clean, bodyPaint, MARGIN_X, CONTENT_WIDTH, 1.52f, 9f)
                        }
                    }
                    is DotChatMarkdownBlock.ListGroup -> {
                        for (item in block.items) {
                            val indent = (item.indentLevel * 14f).coerceAtMost(42f)
                            val bullet = item.bullet.ifBlank { "•" }
                            val clean = stripInlineMarkdown(item.text)
                            val textX = MARGIN_X + indent + 14f
                            val textWidth = (CONTENT_WIDTH - indent - 14f).toInt()
                            val itemLayout = buildLayout(clean, bodyPaint, textWidth, 1.48f)
                            ensureSpace(minOf(itemLayout.height.toFloat(), 48f))
                            canvas?.drawText(bullet, MARGIN_X + indent, cursorY + 11f, secondaryPaint)
                            drawStaticLayoutPaginated(clean, bodyPaint, textX, textWidth, 1.48f, 4.5f)
                        }
                        cursorY += 4f
                    }
                    is DotChatMarkdownBlock.Callout -> {
                        val clean = stripInlineMarkdown(block.text)
                        val boxWidth = CONTENT_WIDTH - 22
                        val cLayout = buildLayout(clean, secondaryPaint, boxWidth, 1.48f)
                        val boxHeight = cLayout.height + 16f
                        ensureSpace(minOf(boxHeight, 120f))
                        if (cursorY + boxHeight <= maxContentBottom) {
                            val c = canvas!!
                            c.drawRoundRect(
                                MARGIN_X,
                                cursorY,
                                PAGE_WIDTH - MARGIN_X,
                                cursorY + boxHeight,
                                6f,
                                6f,
                                boxBgPaint
                            )
                            c.drawRect(MARGIN_X, cursorY + 3f, MARGIN_X + 3f, cursorY + boxHeight - 3f, accentPaint)
                            c.save()
                            c.translate(MARGIN_X + 12f, cursorY + 8f)
                            cLayout.draw(c)
                            c.restore()
                            cursorY += boxHeight + 10f
                        } else {
                            drawStaticLayoutPaginated(clean, secondaryPaint, MARGIN_X + 12f, boxWidth, 1.48f, 10f)
                        }
                    }
                    is DotChatMarkdownBlock.CodeBlock -> {
                        val boxWidth = CONTENT_WIDTH - 20
                        val codeText = block.text.trimEnd()
                        val cLayout = buildLayout(codeText, secondaryPaint, boxWidth, 1.4f)
                        val boxHeight = cLayout.height + 16f
                        if (boxHeight < (maxContentBottom - MARGIN_TOP)) {
                            ensureSpace(boxHeight)
                            val c = canvas!!
                            c.drawRoundRect(
                                MARGIN_X,
                                cursorY,
                                PAGE_WIDTH - MARGIN_X,
                                cursorY + boxHeight,
                                6f,
                                6f,
                                boxBgPaint
                            )
                            c.save()
                            c.translate(MARGIN_X + 10f, cursorY + 8f)
                            cLayout.draw(c)
                            c.restore()
                            cursorY += boxHeight + 10f
                        } else {
                            drawStaticLayoutPaginated(codeText, secondaryPaint, MARGIN_X + 10f, boxWidth, 1.4f, 10f)
                        }
                    }
                    is DotChatMarkdownBlock.Divider -> {
                        ensureSpace(16f)
                        cursorY += 4f
                        canvas?.drawLine(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY, hairlinePaint)
                        cursorY += 12f
                    }
                }
            }

            finishCurrentPage()

            val dir = File(context.filesDir, PDF_SUBDIR).apply { mkdirs() }
            val stamp = DateTimeFormatter.ofPattern("MMdd_HHmmss", Locale.ROOT).format(ZonedDateTime.now())
            val baseName = sanitizePdfFileName(cleanTitle, stamp)
            val outFile = File(dir, baseName).let { candidate ->
                if (!candidate.exists()) candidate
                else File(dir, "${baseName.removeSuffix(".pdf")}_$stamp.pdf")
            }

            try {
                FileOutputStream(outFile).use { fos ->
                    document.writeTo(fos)
                }
            } finally {
                document.close()
            }

            val sizeBytes = outFile.length()
            val attachment = DotChatAttachment(
                id = "local-pdf-${UUID.randomUUID().toString().take(8)}",
                kind = "file",
                mimeType = "application/pdf",
                previewUrl = "$LOCAL_PDF_URI_PREFIX${outFile.name}",
                displayName = outFile.name,
                sizeBytes = sizeBytes,
                sourceTag = "local_pdf"
            )
            DotExportedPdfResult(
                file = outFile,
                fileName = outFile.name,
                pageCount = pageNumber,
                sizeBytes = sizeBytes,
                attachment = attachment
            )
        }
    }
}
