package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotKnowledgeTokenizer
import ai.finvo.dot.mobile.core.DotLocalKnowledgeIndex
import ai.finvo.dot.mobile.core.DotLocalPdfFactory
import ai.finvo.dot.mobile.core.DotStandaloneEndpointConfig
import ai.finvo.dot.mobile.core.DotStandaloneToolPolicy
import ai.finvo.dot.mobile.core.DotStandaloneToolTier
import ai.finvo.dot.mobile.core.DotWorkspaceFolderPolicy
import ai.finvo.dot.mobile.core.FileKnowledgeBackend
import ai.finvo.dot.mobile.core.InMemoryKnowledgeBackend
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID

class Stage20StandaloneCapabilitiesTest {

    @Test
    fun hanBigramTokenizerHandlesChineseEnglishAndMixedText() {
        val cnTokens = DotKnowledgeTokenizer.tokenize("差旅报销规范")
        assertEquals(listOf("差旅", "旅报", "报销", "销规", "规范"), cnTokens)

        val singleHan = DotKnowledgeTokenizer.tokenize("税")
        assertEquals(listOf("税"), singleHan)

        val mixed = DotKnowledgeTokenizer.tokenize("UK HMRC 个人所得税 Self-Assessment 2026")
        assertTrue(mixed.contains("uk"))
        assertTrue(mixed.contains("hmrc"))
        assertTrue(mixed.contains("self"))
        assertTrue(mixed.contains("assessment"))
        assertTrue(mixed.contains("2026"))
        assertTrue(mixed.contains("个人"))
        assertTrue(mixed.contains("所得"))
        assertTrue(mixed.contains("得税"))
    }

    @Test
    fun hybridKnowledgeSearchRanksChineseEnglishAndPersistsToFile() {
        val tmpFile = File(System.getProperty("java.io.tmpdir"), "dot-s20-kb-${UUID.randomUUID()}.json")
        try {
            val kb = DotLocalKnowledgeIndex(FileKnowledgeBackend(tmpFile))
            kb.upsertDocument(
                id = "doc-tax",
                title = "英国个人所得税与 Self Assessment 申报清单",
                content = "每年 1 月 31 日前完成英国 HMRC Self Assessment 线上申报，注意保留房租收据与股息凭证。",
                sourceKind = "document",
                tags = listOf("税务", "英国")
            )
            kb.upsertDocument(
                id = "doc-travel",
                title = "团队差旅报销标准",
                content = "一线城市酒店住宿上限 800 元每晚，高铁二等座实报实销，发票抬头填写公司全称。",
                sourceKind = "note",
                tags = listOf("财务", "报销")
            )
            kb.upsertDocument(
                id = "doc-coffee",
                title = "咖啡冲煮参数记录",
                content = "耶加雪菲手冲水温 92 度，粉水比 1:15，总萃取时间 2 分 10 秒。",
                sourceKind = "share_capture",
                tags = listOf("生活")
            )

            assertEquals(3, kb.count())

            // Chinese semantic/bigram query
            val cnHits = kb.search("差旅住宿发票报销", limit = 3)
            assertTrue(cnHits.isNotEmpty())
            assertEquals("doc-travel", cnHits.first().id)
            assertTrue(cnHits.first().snippet.contains("800"))

            // English + mixed query
            val enHits = kb.search("HMRC Self Assessment", limit = 3)
            assertTrue(enHits.isNotEmpty())
            assertEquals("doc-tax", enHits.first().id)

            // Reload from disk to verify persistence
            val reloaded = DotLocalKnowledgeIndex(FileKnowledgeBackend(tmpFile))
            assertEquals(3, reloaded.count())
            val coffeeHits = reloaded.search("耶加雪菲水温", limit = 2)
            assertEquals("doc-coffee", coffeeHits.firstOrNull()?.id)

            reloaded.clearAll()
            assertEquals(0, reloaded.count())
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun hybridKnowledgeSearchReturnsEmptyForUnmatchedQueryAndSupportsDelete() {
        val kb = DotLocalKnowledgeIndex(InMemoryKnowledgeBackend())
        val saved = kb.upsertDocument(title = "项目里程碑", content = "本季度优先交付离线搜索与目录挂载。")
        assertEquals(1, kb.search("离线搜索", limit = 5).size)
        assertTrue(kb.search("完全无关的量子物理词条xyz", limit = 5).isEmpty())
        assertTrue(kb.deleteDocument(saved.id))
        assertEquals(0, kb.count())
    }

    @Test
    fun workspaceFolderPolicyBlocksTraversalSensitiveNamesAndCaps64KB() {
        // Path traversal & illegal inputs
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("../etc/passwd").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("notes/../../secret.txt").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("/etc/hosts").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("\\windows\\system32").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("notes/a\u0000b.md").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("file:///tmp/a.md").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("C:/Users/test.md").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath(".").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("a//b.md").isFailure)

        // Sensitive files & hidden dirs
        val blockedPaths = listOf(
            ".env",
            ".env.local",
            "config/.env.production",
            ".git/config",
            "app/my-secret-token.txt",
            "backup/mac-keychain.json",
            "keys/AuthKey_DEMO123456.p8",
            "certs/server.pem",
            "ssl/private.key",
            "credentials.json",
            "sub/credentials_prod.yaml"
        )
        for (p in blockedPaths) {
            assertTrue("Expected blocked path: $p", DotWorkspaceFolderPolicy.validateRelativePath(p).isFailure)
        }

        // Valid paths
        val valid = DotWorkspaceFolderPolicy.validateRelativePath("notes/2026/weekly-summary.md")
        assertTrue(valid.isSuccess)
        assertEquals(listOf("notes", "2026", "weekly-summary.md"), valid.getOrThrow())
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("", allowEmpty = true).isSuccess)
        assertTrue(DotWorkspaceFolderPolicy.validateRelativePath("", allowEmpty = false).isFailure)

        // Searchable extensions & symlink mime
        assertTrue(DotWorkspaceFolderPolicy.isSearchableFileName("README.md"))
        assertTrue(DotWorkspaceFolderPolicy.isSearchableFileName("data.yaml"))
        assertTrue(DotWorkspaceFolderPolicy.isSearchableFileName("export.csv"))
        assertFalse(DotWorkspaceFolderPolicy.isSearchableFileName("binary.apk"))
        assertFalse(DotWorkspaceFolderPolicy.isSearchableFileName(".env"))
        assertTrue(DotWorkspaceFolderPolicy.isSymlinkMime("inode/symlink"))

        // 64KB cap & line slicing
        val bigText = (1..2500).joinToString("\n") { "第 $it 行：这是一段用于验证 64KB 读取上限的中文测试内容。" }
        assertTrue(bigText.toByteArray(Charsets.UTF_8).size > DotWorkspaceFolderPolicy.MAX_READ_BYTES)
        val fullSlice = DotWorkspaceFolderPolicy.sliceAndCapContent(bigText)
        assertTrue(fullSlice.truncated)
        assertTrue(fullSlice.content.toByteArray(Charsets.UTF_8).size <= DotWorkspaceFolderPolicy.MAX_READ_BYTES)

        val ranged = DotWorkspaceFolderPolicy.sliceAndCapContent("L1\nL2\nL3\nL4\nL5", startLine = 2, endLine = 4)
        assertEquals("L2\nL3\nL4", ranged.content)
        assertEquals(5, ranged.totalLines)
        assertEquals(2, ranged.startLine)
        assertEquals(4, ranged.endLine)
        assertFalse(ranged.truncated)

        // Symlink detection on local filesystem
        val root = Files.createTempDirectory("dot-s20-ws-root").toFile()
        val outside = Files.createTempFile("dot-s20-outside", ".txt").toFile()
        try {
            val normal = File(root, "ok.md").apply { writeText("hello") }
            assertFalse(DotWorkspaceFolderPolicy.isLocalSymlinkInChain(root, normal))
            val linkPath = File(root, "escape.md").toPath()
            Files.createSymbolicLink(linkPath, outside.toPath())
            assertTrue(DotWorkspaceFolderPolicy.isLocalSymlinkInChain(root, linkPath.toFile()))
        } finally {
            root.deleteRecursively()
            outside.delete()
        }
    }

    @Test
    fun workspaceFolderWriteTieredPolicyAndDeleteProhibition() {
        val createArgs = buildJsonObject { put("path", "notes/new.md"); put("mode", "create") }
        val appendArgs = buildJsonObject { put("path", "notes/log.md"); put("mode", "append") }
        val overwriteArgs = buildJsonObject { put("path", "notes/existing.md"); put("mode", "overwrite") }
        val deleteArgs = buildJsonObject { put("path", "notes/existing.md"); put("mode", "delete") }

        assertEquals(
            DotStandaloneToolTier.DIRECT_LIGHT_WRITE,
            DotStandaloneToolPolicy.effectiveTier("workspace_folder.write", createArgs, fileExists = false)
        )
        assertEquals(
            DotStandaloneToolTier.DIRECT_LIGHT_WRITE,
            DotStandaloneToolPolicy.effectiveTier("workspace_folder.write", appendArgs, fileExists = true)
        )
        // Overwriting an existing file MUST require sentinel confirmation
        assertEquals(
            DotStandaloneToolTier.SENTINEL_CONFIRM,
            DotStandaloneToolPolicy.effectiveTier("workspace_folder.write", overwriteArgs, fileExists = true)
        )
        // Overwriting a non-existent file acts like create (directLightWrite)
        assertEquals(
            DotStandaloneToolTier.DIRECT_LIGHT_WRITE,
            DotStandaloneToolPolicy.effectiveTier("workspace_folder.write", overwriteArgs, fileExists = false)
        )
        // File deletion is strictly prohibited
        assertNull(DotStandaloneToolPolicy.effectiveTier("workspace_folder.write", deleteArgs, fileExists = true))
        assertTrue(DotWorkspaceFolderPolicy.validateWriteMode("delete").isFailure)
        assertTrue(DotWorkspaceFolderPolicy.validateWriteMode("remove").isFailure)
        assertEquals("准奏覆盖", DotStandaloneToolPolicy.primaryConfirmLabel("workspace_folder.write"))
    }

    @Test
    fun stage20ToolPoliciesAndEndpointIsConfigured() {
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("clipboard.read"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("clipboard.write"))
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("workspace_folder.list"))
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("workspace_folder.search"))
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("workspace_folder.read"))
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("knowledge.search"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("knowledge.save"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("document.export_pdf"))

        val cfg = DotStandaloneEndpointConfig(enabled = true, apiKey = "sk-test1234567890abcdef")
        assertTrue(cfg.isConfigured)
        val disabledCfg = DotStandaloneEndpointConfig(enabled = false, apiKey = "sk-test1234567890abcdef")
        assertFalse(disabledCfg.isConfigured)
    }

    @Test
    fun localPdfFactorySanitizesNamesStripsMarkdownAndBlocksTraversal() {
        assertEquals("季度复盘_2026.pdf", DotLocalPdfFactory.sanitizePdfFileName("季度复盘/2026"))
        assertFalse(DotLocalPdfFactory.sanitizePdfFileName("../evil/report").contains(".."))
        assertEquals(
            "重点结论 与 官网 (https://example.com)",
            DotLocalPdfFactory.stripInlineMarkdown("**重点结论** 与 [官网](https://example.com)")
        )

        val tmpDir = Files.createTempDirectory("dot-s20-pdf-dir").toFile()
        try {
            val pdfDir = File(tmpDir, DotLocalPdfFactory.PDF_SUBDIR).apply { mkdirs() }
            val pdfFile = File(pdfDir, "brief.pdf").apply { writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46)) }
            assertNotNull(DotLocalPdfFactory.resolveLocalPdfFile(tmpDir, "${DotLocalPdfFactory.LOCAL_PDF_URI_PREFIX}brief.pdf"))
            assertNull(DotLocalPdfFactory.resolveLocalPdfFile(tmpDir, "${DotLocalPdfFactory.LOCAL_PDF_URI_PREFIX}../brief.pdf"))
            assertNull(DotLocalPdfFactory.resolveLocalPdfFile(tmpDir, "/api/attachments/brief.pdf"))
            assertTrue(pdfFile.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
