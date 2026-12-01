package ai.finvo.dot.mobile.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.Locale
import java.util.UUID

@Serializable
data class DotMountedFolder(
    val id: String = "fld-${UUID.randomUUID().toString().take(8)}",
    val name: String,
    val treeUri: String,
    val addedAt: String = Instant.now().toString()
)

data class DotWorkspaceEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val mimeType: String = ""
)

data class DotWorkspaceSearchMatch(
    val folderName: String,
    val relativePath: String,
    val lineNumber: Int,
    val snippet: String
)

data class DotWorkspaceReadResult(
    val folderName: String,
    val relativePath: String,
    val content: String,
    val totalLines: Int,
    val startLine: Int,
    val endLine: Int,
    val truncated: Boolean
)

data class DotWorkspaceWriteResult(
    val folderName: String,
    val relativePath: String,
    val mode: String,
    val bytesWritten: Int
)

object DotWorkspaceFolderPolicy {
    const val MAX_MOUNTED_FOLDERS = 3
    const val MAX_READ_BYTES = 64 * 1024
    const val MAX_SEARCH_FILE_BYTES = 256 * 1024
    const val MAX_SEARCH_FILES = 200
    const val MAX_SEARCH_DEPTH = 5
    const val MAX_SEARCH_MATCHES = 30

    val SEARCHABLE_EXTENSIONS: Set<String> = setOf("md", "txt", "json", "csv", "yaml", "yml")
    val ALLOWED_WRITE_MODES: Set<String> = setOf("create", "append", "overwrite")

    private val SENSITIVE_EXTENSIONS = setOf("p8", "pem", "key", "p12", "pfx", "jks", "keystore")
    private val SENSITIVE_EXACT = setOf(".git", ".ssh", ".gnupg", "id_rsa", "id_ed25519", "id_ecdsa")

    fun isSensitiveName(rawName: String): Boolean {
        val name = rawName.trim().lowercase(Locale.ROOT)
        if (name.isEmpty()) return true
        if (name in SENSITIVE_EXACT) return true
        if (name.startsWith(".env")) return true
        if (name.contains("secret")) return true
        if (name.contains("keychain")) return true
        if (name.startsWith("credentials") || name.contains("credentials.")) return true
        val ext = name.substringAfterLast('.', "")
        if (ext.isNotEmpty() && name.contains('.') && ext in SENSITIVE_EXTENSIONS) return true
        return false
    }

    fun isSymlinkMime(mimeType: String?): Boolean {
        val lower = mimeType?.lowercase(Locale.ROOT).orEmpty()
        return lower == "inode/symlink" || lower.contains("symlink")
    }

    fun isSearchableFileName(name: String): Boolean {
        if (isSensitiveName(name)) return false
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return false
        val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
        return ext in SEARCHABLE_EXTENSIONS
    }

    fun validateRelativePath(rawPath: String, allowEmpty: Boolean = false): Result<List<String>> {
        if (rawPath.indexOf('\u0000') >= 0) {
            return Result.failure(IllegalArgumentException("路径包含非法空字节，已拦截"))
        }
        if (rawPath.any { it.code < 32 }) {
            return Result.failure(IllegalArgumentException("路径包含控制字符，已拦截"))
        }
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) {
            return if (allowEmpty) Result.success(emptyList())
            else Result.failure(IllegalArgumentException("文件路径不能为空"))
        }
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) {
            return Result.failure(IllegalArgumentException("仅允许目录内相对路径，禁止绝对路径"))
        }
        if (trimmed.contains("://") || (trimmed.length >= 2 && trimmed[0].isLetter() && trimmed[1] == ':')) {
            return Result.failure(IllegalArgumentException("禁止使用 URI 或盘符路径"))
        }
        val normalized = trimmed.replace('\\', '/').let {
            if (allowEmpty) it.trimEnd('/') else it
        }
        if (normalized.isEmpty()) {
            return if (allowEmpty) Result.success(emptyList())
            else Result.failure(IllegalArgumentException("文件路径不能为空"))
        }
        val segments = normalized.split('/')
        for (seg in segments) {
            if (seg.isEmpty() || seg == "." || seg == ".." || seg.contains("..")) {
                return Result.failure(IllegalArgumentException("检测到目录穿越或非法路径片段，已拦截"))
            }
            if (isSensitiveName(seg)) {
                return Result.failure(IllegalArgumentException("敏感文件或受保护目录「$seg」禁止访问"))
            }
        }
        return Result.success(segments)
    }

    fun validateWriteMode(rawMode: String?): Result<String> {
        val mode = rawMode?.trim()?.lowercase(Locale.ROOT).orEmpty().ifEmpty { "create" }
        if (mode == "delete" || mode == "remove" || mode == "rm") {
            return Result.failure(IllegalArgumentException("安全策略禁止通过工具删除本机挂载目录中的文件"))
        }
        if (mode !in ALLOWED_WRITE_MODES) {
            return Result.failure(IllegalArgumentException("不支持的写入模式「$mode」，仅支持 create / append / overwrite"))
        }
        return Result.success(mode)
    }

    fun sliceAndCapContent(
        rawText: String,
        startLine: Int? = null,
        endLine: Int? = null,
        maxBytes: Int = MAX_READ_BYTES
    ): DotWorkspaceReadSlice {
        val normalized = rawText.replace("\r\n", "\n")
        val lines = if (normalized.isEmpty()) emptyList() else normalized.split('\n')
        val totalLines = lines.size
        val actualStart = (startLine ?: 1).coerceAtLeast(1)
        val actualEnd = (endLine ?: totalLines.coerceAtLeast(1)).coerceIn(actualStart, totalLines.coerceAtLeast(actualStart))

        val sliced = if (lines.isEmpty() || actualStart > totalLines) {
            ""
        } else {
            lines.subList(actualStart - 1, actualEnd.coerceAtMost(totalLines)).joinToString("\n")
        }
        val (capped, wasTruncated) = capUtf8Bytes(sliced, maxBytes)
        return DotWorkspaceReadSlice(
            content = capped,
            totalLines = totalLines,
            startLine = if (lines.isEmpty()) 0 else actualStart.coerceAtMost(totalLines),
            endLine = if (lines.isEmpty()) 0 else actualEnd.coerceAtMost(totalLines),
            truncated = wasTruncated
        )
    }

    fun capUtf8Bytes(text: String, maxBytes: Int = MAX_READ_BYTES): Pair<String, Boolean> {
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        if (rawBytes.size <= maxBytes) return text to false
        val sb = StringBuilder()
        var used = 0
        for (ch in text) {
            val len = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + len > maxBytes) break
            sb.append(ch)
            used += len
        }
        return sb.toString() to true
    }

    fun isLocalSymlinkInChain(rootDir: File, targetFile: File): Boolean {
        return runCatching {
            val canonicalRoot = rootDir.canonicalPath
            var cursor: File? = targetFile
            while (cursor != null) {
                if (Files.isSymbolicLink(cursor.toPath())) return@runCatching true
                if (cursor.canonicalPath == canonicalRoot) break
                cursor = cursor.parentFile
            }
            val canonicalTarget = targetFile.canonicalPath
            !(canonicalTarget == canonicalRoot || canonicalTarget.startsWith("$canonicalRoot${File.separator}"))
        }.getOrDefault(true)
    }

    fun inferMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "csv" -> "text/csv"
            "yaml", "yml" -> "text/plain"
            else -> "text/plain"
        }
    }
}

data class DotWorkspaceReadSlice(
    val content: String,
    val totalLines: Int,
    val startLine: Int,
    val endLine: Int,
    val truncated: Boolean
)

class DotWorkspaceFolderManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("dot_workspace_folders", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    fun listMountedFolders(): List<DotMountedFolder> = synchronized(lock) {
        val raw = prefs.getString(PREFS_KEY, null) ?: return emptyList()
        runCatching { json.decodeFromString<List<DotMountedFolder>>(raw) }.getOrDefault(emptyList())
    }

    fun mountFolder(treeUri: Uri): Result<DotMountedFolder> = synchronized(lock) {
        val current = listMountedFolders().toMutableList()
        val uriStr = treeUri.toString()
        current.firstOrNull { it.treeUri == uriStr }?.let { return Result.success(it) }
        if (current.size >= DotWorkspaceFolderPolicy.MAX_MOUNTED_FOLDERS) {
            return Result.failure(IllegalStateException("最多同时挂载 ${DotWorkspaceFolderPolicy.MAX_MOUNTED_FOLDERS} 个本机目录，请先移除一个旧目录"))
        }

        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, rwFlags)
        }.isSuccess || runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess

        if (!persisted) {
            return Result.failure(IllegalStateException("未能获取目录持久访问授权"))
        }

        val displayName = resolveTreeDisplayName(treeUri)
        if (DotWorkspaceFolderPolicy.isSensitiveName(displayName)) {
            runCatching { context.contentResolver.releasePersistableUriPermission(treeUri, rwFlags) }
            return Result.failure(IllegalArgumentException("该目录名称属于受保护路径，禁止挂载"))
        }

        val mounted = DotMountedFolder(
            name = displayName,
            treeUri = uriStr
        )
        current.add(mounted)
        saveFoldersLocked(current)
        Result.success(mounted)
    }

    fun unmountFolder(idOrUri: String): Boolean = synchronized(lock) {
        val current = listMountedFolders()
        val target = current.firstOrNull { it.id == idOrUri || it.treeUri == idOrUri } ?: return false
        runCatching {
            val uri = Uri.parse(target.treeUri)
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        }
        saveFoldersLocked(current.filterNot { it.id == target.id })
        true
    }

    fun resolveFolder(folderQuery: String?): DotMountedFolder? {
        val mounted = listMountedFolders()
        if (mounted.isEmpty()) return null
        val clean = folderQuery?.trim().orEmpty()
        if (clean.isEmpty()) return if (mounted.size == 1) mounted.first() else null
        return mounted.firstOrNull { it.id.equals(clean, ignoreCase = true) }
            ?: mounted.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: mounted.firstOrNull { it.name.contains(clean, ignoreCase = true) }
    }

    fun listEntries(folderQuery: String?, relPath: String? = null): Result<Pair<DotMountedFolder, List<DotWorkspaceEntry>>> {
        val folder = resolveFolder(folderQuery)
            ?: return Result.failure(IllegalStateException(missingFolderMessage(folderQuery)))
        val segments = DotWorkspaceFolderPolicy.validateRelativePath(relPath.orEmpty(), allowEmpty = true)
            .getOrElse { return Result.failure(it) }
        return runCatching {
            val treeUri = Uri.parse(folder.treeUri)
            val targetDocId = resolveDocId(treeUri, segments)
                ?: throw IllegalArgumentException("目录路径不存在：${relPath.orEmpty().ifBlank { "/" }}")
            val entries = queryChildren(treeUri, targetDocId, segments.joinToString("/"))
            folder to entries
        }
    }

    fun searchFiles(folderQuery: String?, query: String, maxResults: Int = 20): Result<List<DotWorkspaceSearchMatch>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.failure(IllegalArgumentException("搜索关键词不能为空"))
        val mounted = listMountedFolders()
        if (mounted.isEmpty()) return Result.failure(IllegalStateException("尚未挂载本机目录，请在「连接 → 本机挂载目录」添加"))

        val targets = if (folderQuery.isNullOrBlank()) {
            mounted
        } else {
            val found = resolveFolder(folderQuery)
                ?: return Result.failure(IllegalStateException(missingFolderMessage(folderQuery)))
            listOf(found)
        }

        val cappedLimit = maxResults.coerceIn(1, DotWorkspaceFolderPolicy.MAX_SEARCH_MATCHES)
        val matches = mutableListOf<DotWorkspaceSearchMatch>()
        var filesScanned = 0
        val lowerQuery = cleanQuery.lowercase(Locale.ROOT)

        for (folder in targets) {
            if (matches.size >= cappedLimit || filesScanned >= DotWorkspaceFolderPolicy.MAX_SEARCH_FILES) break
            val treeUri = Uri.parse(folder.treeUri)
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val queue = ArrayDeque<Triple<String, String, Int>>()
            queue.add(Triple(rootDocId, "", 0))

            while (queue.isNotEmpty() && matches.size < cappedLimit && filesScanned < DotWorkspaceFolderPolicy.MAX_SEARCH_FILES) {
                val (docId, prefix, depth) = queue.removeFirst()
                val children = runCatching { queryChildrenRaw(treeUri, docId) }.getOrDefault(emptyList())
                for (child in children) {
                    if (matches.size >= cappedLimit || filesScanned >= DotWorkspaceFolderPolicy.MAX_SEARCH_FILES) break
                    if (DotWorkspaceFolderPolicy.isSensitiveName(child.name)) continue
                    if (DotWorkspaceFolderPolicy.isSymlinkMime(child.mimeType)) continue
                    val childRel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                    if (child.isDirectory) {
                        if (depth < DotWorkspaceFolderPolicy.MAX_SEARCH_DEPTH) {
                            queue.add(Triple(child.docId, childRel, depth + 1))
                        }
                    } else if (DotWorkspaceFolderPolicy.isSearchableFileName(child.name) &&
                        child.sizeBytes <= DotWorkspaceFolderPolicy.MAX_SEARCH_FILE_BYTES
                    ) {
                        filesScanned += 1
                        val text = runCatching {
                            readDocBytesCapped(treeUri, child.docId, DotWorkspaceFolderPolicy.MAX_SEARCH_FILE_BYTES)
                                .toString(Charsets.UTF_8)
                        }.getOrNull() ?: continue
                        val lines = text.replace("\r\n", "\n").split('\n')
                        for ((idx, line) in lines.withIndex()) {
                            if (line.lowercase(Locale.ROOT).contains(lowerQuery)) {
                                matches.add(
                                    DotWorkspaceSearchMatch(
                                        folderName = folder.name,
                                        relativePath = childRel,
                                        lineNumber = idx + 1,
                                        snippet = line.trim().take(180)
                                    )
                                )
                                if (matches.size >= cappedLimit) break
                            }
                        }
                    }
                }
            }
        }
        return Result.success(matches)
    }

    fun readFile(
        folderQuery: String?,
        relPath: String,
        startLine: Int? = null,
        endLine: Int? = null
    ): Result<DotWorkspaceReadResult> {
        val folder = resolveFolder(folderQuery)
            ?: return Result.failure(IllegalStateException(missingFolderMessage(folderQuery)))
        val segments = DotWorkspaceFolderPolicy.validateRelativePath(relPath, allowEmpty = false)
            .getOrElse { return Result.failure(it) }

        return runCatching {
            val treeUri = Uri.parse(folder.treeUri)
            val node = resolveNode(treeUri, segments)
                ?: throw IllegalArgumentException("未找到文件：${segments.joinToString("/")}")
            if (node.isDirectory) {
                throw IllegalArgumentException("目标路径是目录，请使用 workspace_folder.list 查看")
            }
            if (DotWorkspaceFolderPolicy.isSymlinkMime(node.mimeType)) {
                throw IllegalArgumentException("安全策略禁止读取符号链接文件")
            }
            // Read slightly above 64KB if line slicing is requested (up to 256KB), then cap output strictly at 64KB
            val rawCap = if (startLine != null || endLine != null) DotWorkspaceFolderPolicy.MAX_SEARCH_FILE_BYTES else DotWorkspaceFolderPolicy.MAX_READ_BYTES + 1024
            val rawBytes = readDocBytesCapped(treeUri, node.docId, rawCap)
            val text = rawBytes.toString(Charsets.UTF_8)
            val slice = DotWorkspaceFolderPolicy.sliceAndCapContent(
                rawText = text,
                startLine = startLine,
                endLine = endLine,
                maxBytes = DotWorkspaceFolderPolicy.MAX_READ_BYTES
            )
            DotWorkspaceReadResult(
                folderName = folder.name,
                relativePath = segments.joinToString("/"),
                content = slice.content,
                totalLines = slice.totalLines,
                startLine = slice.startLine,
                endLine = slice.endLine,
                truncated = slice.truncated || rawBytes.size >= rawCap
            )
        }
    }

    fun fileExists(folderQuery: String?, relPath: String): Boolean {
        val folder = resolveFolder(folderQuery) ?: return false
        val segments = DotWorkspaceFolderPolicy.validateRelativePath(relPath, allowEmpty = false).getOrNull() ?: return false
        val treeUri = Uri.parse(folder.treeUri)
        val node = runCatching { resolveNode(treeUri, segments) }.getOrNull()
        return node != null && !node.isDirectory
    }

    fun writeFile(
        folderQuery: String?,
        relPath: String,
        content: String,
        rawMode: String?
    ): Result<DotWorkspaceWriteResult> {
        val folder = resolveFolder(folderQuery)
            ?: return Result.failure(IllegalStateException(missingFolderMessage(folderQuery)))
        val segments = DotWorkspaceFolderPolicy.validateRelativePath(relPath, allowEmpty = false)
            .getOrElse { return Result.failure(it) }
        val mode = DotWorkspaceFolderPolicy.validateWriteMode(rawMode)
            .getOrElse { return Result.failure(it) }

        return runCatching {
            val treeUri = Uri.parse(folder.treeUri)
            val parentSegments = segments.dropLast(1)
            val fileName = segments.last()
            val parentDocId = ensureDirectoryChain(treeUri, parentSegments)
            val existing = queryChildrenRaw(treeUri, parentDocId).firstOrNull { it.name == fileName }

            if (existing != null && existing.isDirectory) {
                throw IllegalArgumentException("目标路径已是目录，无法写入文件")
            }
            if (existing != null && DotWorkspaceFolderPolicy.isSymlinkMime(existing.mimeType)) {
                throw IllegalArgumentException("安全策略禁止写入符号链接")
            }
            if (mode == "create" && existing != null) {
                throw IllegalStateException("文件「${segments.joinToString("/")}」已存在；如需追加请用 append，如需覆盖请用 overwrite 并经用户确认")
            }

            val targetUri = if (existing != null) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
                DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    DotWorkspaceFolderPolicy.inferMimeType(fileName),
                    fileName
                ) ?: throw IllegalStateException("无法在挂载目录中创建文件「$fileName」")
            }

            val bytes = content.toByteArray(Charsets.UTF_8)
            val openMode = if (mode == "append" && existing != null) "wa" else "wt"
            context.contentResolver.openOutputStream(targetUri, openMode)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("无法打开目标文件写入流")

            DotWorkspaceWriteResult(
                folderName = folder.name,
                relativePath = segments.joinToString("/"),
                mode = mode,
                bytesWritten = bytes.size
            )
        }
    }

    private data class SafChild(
        val docId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long
    ) {
        val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (rootDocId != null) {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val queried = runCatching {
                context.contentResolver.query(
                    docUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
                }
            }.getOrNull()
            if (queried != null) return queried
        }
        return treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "挂载目录" } ?: "挂载目录"
    }

    private fun resolveDocId(treeUri: Uri, segments: List<String>): String? {
        var current = DocumentsContract.getTreeDocumentId(treeUri)
        for (seg in segments) {
            val next = queryChildrenRaw(treeUri, current).firstOrNull { it.name == seg } ?: return null
            if (DotWorkspaceFolderPolicy.isSymlinkMime(next.mimeType)) return null
            current = next.docId
        }
        return current
    }

    private fun resolveNode(treeUri: Uri, segments: List<String>): SafChild? {
        var current = DocumentsContract.getTreeDocumentId(treeUri)
        var lastNode: SafChild? = null
        for ((idx, seg) in segments.withIndex()) {
            val next = queryChildrenRaw(treeUri, current).firstOrNull { it.name == seg } ?: return null
            if (DotWorkspaceFolderPolicy.isSymlinkMime(next.mimeType)) return null
            if (idx < segments.lastIndex && !next.isDirectory) return null
            current = next.docId
            lastNode = next
        }
        return lastNode
    }

    private fun ensureDirectoryChain(treeUri: Uri, parentSegments: List<String>): String {
        var current = DocumentsContract.getTreeDocumentId(treeUri)
        for (seg in parentSegments) {
            val existing = queryChildrenRaw(treeUri, current).firstOrNull { it.name == seg }
            current = if (existing != null) {
                if (!existing.isDirectory) throw IllegalArgumentException("路径段「$seg」不是目录")
                existing.docId
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, current)
                val createdUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    seg
                ) ?: throw IllegalStateException("无法创建子目录「$seg」")
                DocumentsContract.getDocumentId(createdUri)
            }
        }
        return current
    }

    private fun queryChildren(treeUri: Uri, parentDocId: String, prefix: String): List<DotWorkspaceEntry> {
        return queryChildrenRaw(treeUri, parentDocId)
            .filter { !DotWorkspaceFolderPolicy.isSensitiveName(it.name) && !DotWorkspaceFolderPolicy.isSymlinkMime(it.mimeType) }
            .sortedWith(compareByDescending<SafChild> { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
            .map { child ->
                DotWorkspaceEntry(
                    name = child.name,
                    relativePath = if (prefix.isEmpty()) child.name else "$prefix/${child.name}",
                    isDirectory = child.isDirectory,
                    sizeBytes = child.sizeBytes,
                    mimeType = child.mimeType
                )
            }
    }

    private fun queryChildrenRaw(treeUri: Uri, parentDocId: String): List<SafChild> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val out = mutableListOf<SafChild>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                if (name.isNotBlank()) {
                    out.add(SafChild(docId = docId, name = name, mimeType = mime, sizeBytes = size))
                }
            }
        }
        return out
    }

    private fun readDocBytesCapped(treeUri: Uri, docId: String, maxBytes: Int): ByteArray {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val buffer = ByteArrayOutputStream()
        context.contentResolver.openInputStream(docUri)?.use { input ->
            val chunk = ByteArray(4096)
            var total = 0
            while (total < maxBytes) {
                val toRead = minOf(chunk.size, maxBytes - total)
                val read = input.read(chunk, 0, toRead)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
                total += read
            }
        } ?: throw IllegalStateException("无法读取文件内容")
        return buffer.toByteArray()
    }

    private fun missingFolderMessage(folderQuery: String?): String {
        val mounted = listMountedFolders()
        if (mounted.isEmpty()) return "尚未挂载本机目录，请先在「连接 → 本机挂载目录」选择授权目录"
        if (folderQuery.isNullOrBlank()) {
            return "当前挂载了多个目录（${mounted.joinToString("、") { it.name }}），请指定 folder 参数"
        }
        return "未找到名为「$folderQuery」的挂载目录；当前可用：${mounted.joinToString("、") { it.name }}"
    }

    private fun saveFoldersLocked(list: List<DotMountedFolder>) {
        prefs.edit().putString(PREFS_KEY, json.encodeToString(list)).apply()
    }

    companion object {
        private const val PREFS_KEY = "mounted_folders_v1"
    }
}
