package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotChatAttachment
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage18MediaInboxTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun decodesLegacyImageAttachmentAndFullStage18MediaAttachments() {
        val legacy = json.decodeFromString<DotChatAttachment>(
            """
            {
              "id": "att-1",
              "kind": "image",
              "mimeType": "image/png",
              "previewUrl": "/api/attachments/att-1.png",
              "width": 1200,
              "height": 800
            }
            """.trimIndent()
        )
        assertEquals("image", legacy.normalizedKind)
        assertTrue(legacy.isImage)
        assertEquals("att-1.png", legacy.resolvedDisplayName)
        assertNull(legacy.formattedSize)

        val video = json.decodeFromString<DotChatAttachment>(
            """
            {
              "id": "att-2",
              "kind": "video",
              "mimeType": "video/mp4",
              "previewUrl": "/api/attachments/att-2.mp4",
              "downloadUrl": "/api/attachments/att-2.mp4?download=1",
              "displayName": "2026-Q4发布会.mp4",
              "sizeBytes": 12582912,
              "durationSec": 42.5,
              "sourceTag": "dot-send"
            }
            """.trimIndent()
        )
        assertEquals("video", video.normalizedKind)
        assertTrue(video.isVideo)
        assertEquals("2026-Q4发布会.mp4", video.resolvedDisplayName)
        assertEquals("mp4", video.fileExtension)
        assertEquals("12.0 MB", video.formattedSize)
    }

    @Test
    fun classifiesAudioHtmlPdfAndArchiveFilesCorrectly() {
        val audio = DotChatAttachment(
            id = "a1",
            kind = "auto",
            mimeType = "audio/mpeg",
            previewUrl = "/api/attachments/att-a1.mp3",
            displayName = "brief.mp3",
            sizeBytes = 512_000L
        )
        assertEquals("audio", audio.normalizedKind)
        assertTrue(audio.isAudio)
        assertEquals("500 KB", audio.formattedSize)

        val html = DotChatAttachment(
            id = "h1",
            kind = "auto",
            mimeType = "text/html; charset=utf-8",
            previewUrl = "/api/attachments/att-h1.html",
            displayName = "preview.html"
        )
        assertEquals("html", html.normalizedKind)
        assertTrue(html.isHTML)

        val pdf = DotChatAttachment(
            id = "p1",
            kind = "auto",
            mimeType = "application/pdf",
            previewUrl = "/api/attachments/att-p1.pdf",
            displayName = "report.pdf"
        )
        assertEquals("pdf", pdf.normalizedKind)
        assertTrue(pdf.isDocumentPreviewable)

        val zip = DotChatAttachment(
            id = "z1",
            kind = "file",
            mimeType = "application/zip",
            previewUrl = "/api/attachments/att-z1.zip",
            displayName = "bundle.zip"
        )
        assertEquals("file", zip.normalizedKind)
        assertFalse(zip.isDocumentPreviewable)
    }
}
