package ai.finvo.dot.mobile.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlin.math.ln

@Serializable
data class DotKnowledgeDoc(
    val id: String = "kb-${UUID.randomUUID().toString().take(8)}",
    val title: String,
    val content: String,
    val sourceKind: String = "note",
    val tags: List<String> = emptyList(),
    val updatedAt: String = Instant.now().toString()
)

data class DotKnowledgeSearchHit(
    val id: String,
    val title: String,
    val sourceKind: String,
    val snippet: String,
    val score: Double,
    val updatedAt: String,
    val tags: List<String> = emptyList()
)

object DotKnowledgeTokenizer {
    fun normalize(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    fun isHanChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0xF900..0xFAFF)
    }

    /**
     * Emits English/numeric word tokens + Han (CJK) bigrams (and single-char Han fallback for 1-char runs).
     */
    fun tokenize(raw: String): List<String> {
        val norm = normalize(raw)
        val tokens = mutableListOf<String>()
        val latinBuf = StringBuilder()
        val hanBuf = StringBuilder()

        fun flushLatin() {
            if (latinBuf.isNotEmpty()) {
                val word = latinBuf.toString()
                if (word.length >= 2 || word.all { it.isDigit() }) {
                    tokens.add(word)
                }
                latinBuf.setLength(0)
            }
        }

        fun flushHan() {
            if (hanBuf.isNotEmpty()) {
                val run = hanBuf.toString()
                if (run.length == 1) {
                    tokens.add(run)
                } else {
                    for (i in 0 until run.length - 1) {
                        tokens.add(run.substring(i, i + 2))
                    }
                }
                hanBuf.setLength(0)
            }
        }

        for (ch in norm) {
            when {
                isHanChar(ch) -> {
                    flushLatin()
                    hanBuf.append(ch)
                }
                ch.isLetterOrDigit() || ch == '_' -> {
                    flushHan()
                    latinBuf.append(ch)
                }
                else -> {
                    flushLatin()
                    flushHan()
                }
            }
        }
        flushLatin()
        flushHan()
        return tokens
    }

    /**
     * Character-level bigrams (Han bigrams + Latin character trigrams/word stems) for the second RRF retrieval channel.
     */
    fun charNgrams(raw: String): Set<String> {
        val norm = normalize(raw)
        val grams = HashSet<String>()
        val compact = StringBuilder()
        for (ch in norm) {
            if (isHanChar(ch) || ch.isLetterOrDigit()) {
                compact.append(ch)
            } else {
                emitGrams(compact, grams)
                compact.setLength(0)
            }
        }
        emitGrams(compact, grams)
        return grams
    }

    private fun emitGrams(buf: StringBuilder, out: MutableSet<String>) {
        val s = buf.toString()
        if (s.isEmpty()) return
        if (s.length == 1) {
            out.add(s)
            return
        }
        for (i in 0 until s.length - 1) {
            out.add(s.substring(i, i + 2))
        }
        if (s.length >= 3 && s.none { isHanChar(it) }) {
            for (i in 0 until s.length - 2) {
                out.add(s.substring(i, i + 3))
            }
        }
    }
}

interface DotKnowledgeStorageBackend {
    fun upsert(doc: DotKnowledgeDoc)
    fun delete(id: String): Boolean
    fun loadAll(): List<DotKnowledgeDoc>
    fun clearAll()
    fun count(): Int
}

class InMemoryKnowledgeBackend : DotKnowledgeStorageBackend {
    private val map = LinkedHashMap<String, DotKnowledgeDoc>()
    private val lock = Any()

    override fun upsert(doc: DotKnowledgeDoc) = synchronized(lock) { map[doc.id] = doc }
    override fun delete(id: String): Boolean = synchronized(lock) { map.remove(id) != null }
    override fun loadAll(): List<DotKnowledgeDoc> = synchronized(lock) { map.values.toList() }
    override fun clearAll() = synchronized(lock) { map.clear() }
    override fun count(): Int = synchronized(lock) { map.size }
}

class FileKnowledgeBackend(private val file: File) : DotKnowledgeStorageBackend {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val cache = LinkedHashMap<String, DotKnowledgeDoc>()

    init {
        loadFromDiskLocked()
    }

    override fun upsert(doc: DotKnowledgeDoc) = synchronized(lock) {
        cache[doc.id] = doc
        persistLocked()
    }

    override fun delete(id: String): Boolean = synchronized(lock) {
        val removed = cache.remove(id) != null
        if (removed) persistLocked()
        removed
    }

    override fun loadAll(): List<DotKnowledgeDoc> = synchronized(lock) { cache.values.toList() }

    override fun clearAll() = synchronized(lock) {
        cache.clear()
        persistLocked()
    }

    override fun count(): Int = synchronized(lock) { cache.size }

    private fun loadFromDiskLocked() {
        if (!file.exists()) return
        val items = runCatching { json.decodeFromString<List<DotKnowledgeDoc>>(file.readText()) }
            .getOrDefault(emptyList())
        cache.clear()
        items.forEach { cache[it.id] = it }
    }

    private fun persistLocked() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(cache.values.toList()))
        tmp.renameTo(file)
    }
}

class SqliteKnowledgeBackend(context: Context) : DotKnowledgeStorageBackend {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS knowledge_docs (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    content TEXT NOT NULL,
                    source_kind TEXT NOT NULL,
                    tags TEXT NOT NULL,
                    tokens TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_knowledge_updated ON knowledge_docs(updated_at DESC)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            onCreate(db)
        }
    }
    private val lock = Any()

    override fun upsert(doc: DotKnowledgeDoc) = synchronized(lock) {
        val db = helper.writableDatabase
        val tokens = DotKnowledgeTokenizer.tokenize("${doc.title} ${doc.tags.joinToString(" ")} ${doc.content}")
            .joinToString(" ")
        val values = ContentValues().apply {
            put("id", doc.id)
            put("title", doc.title)
            put("content", doc.content)
            put("source_kind", doc.sourceKind)
            put("tags", doc.tags.joinToString(","))
            put("tokens", tokens)
            put("updated_at", doc.updatedAt)
        }
        db.insertWithOnConflict("knowledge_docs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    override fun delete(id: String): Boolean = synchronized(lock) {
        helper.writableDatabase.delete("knowledge_docs", "id = ?", arrayOf(id)) > 0
    }

    override fun loadAll(): List<DotKnowledgeDoc> = synchronized(lock) {
        val out = mutableListOf<DotKnowledgeDoc>()
        val db = helper.readableDatabase
        db.query(
            "knowledge_docs",
            arrayOf("id", "title", "content", "source_kind", "tags", "updated_at"),
            null,
            null,
            null,
            null,
            "updated_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val title = cursor.getString(1)
                val content = cursor.getString(2)
                val sourceKind = cursor.getString(3)
                val rawTags = cursor.getString(4).orEmpty()
                val updatedAt = cursor.getString(5)
                val tags = rawTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                out.add(
                    DotKnowledgeDoc(
                        id = id,
                        title = title,
                        content = content,
                        sourceKind = sourceKind,
                        tags = tags,
                        updatedAt = updatedAt
                    )
                )
            }
        }
        out
    }

    override fun clearAll() = synchronized(lock) {
        helper.writableDatabase.delete("knowledge_docs", null, null)
        Unit
    }

    override fun count(): Int = synchronized(lock) {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM knowledge_docs", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    companion object {
        private const val DB_NAME = "dot_local_knowledge.db"
        private const val DB_VERSION = 1
    }
}

class DotLocalKnowledgeIndex(private val backend: DotKnowledgeStorageBackend) {
    private val lock = Any()

    fun upsertDocument(
        title: String,
        content: String,
        sourceKind: String = "note",
        tags: List<String> = emptyList(),
        id: String? = null
    ): DotKnowledgeDoc {
        val cleanContent = content.trim().take(MAX_DOC_CHARS)
        val cleanTitle = title.trim().ifEmpty {
            cleanContent.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(48) ?: "本机知识条"
        }.take(120)
        val doc = DotKnowledgeDoc(
            id = id?.trim()?.takeIf { it.isNotEmpty() } ?: "kb-${UUID.randomUUID().toString().take(8)}",
            title = cleanTitle,
            content = cleanContent,
            sourceKind = sourceKind.trim().ifEmpty { "note" },
            tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8),
            updatedAt = Instant.now().toString()
        )
        synchronized(lock) {
            backend.upsert(doc)
        }
        return doc
    }

    fun deleteDocument(id: String): Boolean = synchronized(lock) { backend.delete(id) }

    fun count(): Int = synchronized(lock) { backend.count() }

    fun clearAll() = synchronized(lock) { backend.clearAll() }

    fun listRecent(limit: Int = 20): List<DotKnowledgeDoc> = synchronized(lock) {
        backend.loadAll().sortedByDescending { it.updatedAt }.take(limit)
    }

    /**
     * Hybrid retrieval combining:
     * 1) Okapi BM25 lexical channel over English/numeric words + Han bigrams (with title/tag boost)
     * 2) Character n-gram Dice/overlap + exact phrase channel
     * Merged via Reciprocal Rank Fusion (RRF, k = 60).
     */
    fun search(query: String, limit: Int = 5): List<DotKnowledgeSearchHit> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val docs = synchronized(lock) { backend.loadAll() }
        if (docs.isEmpty()) return emptyList()

        val qTokens = DotKnowledgeTokenizer.tokenize(cleanQuery)
        val qNgrams = DotKnowledgeTokenizer.charNgrams(cleanQuery)
        val normQuery = DotKnowledgeTokenizer.normalize(cleanQuery)
        if (qTokens.isEmpty() && qNgrams.isEmpty()) return emptyList()

        // Precompute document token lists & DF
        val docTitleTokens = HashMap<String, List<String>>(docs.size)
        val docBodyTokens = HashMap<String, List<String>>(docs.size)
        val df = HashMap<String, Int>()
        var totalLen = 0.0

        for (doc in docs) {
            val tTokens = DotKnowledgeTokenizer.tokenize("${doc.title} ${doc.tags.joinToString(" ")}")
            val bTokens = DotKnowledgeTokenizer.tokenize(doc.content)
            docTitleTokens[doc.id] = tTokens
            docBodyTokens[doc.id] = bTokens
            totalLen += (tTokens.size * TITLE_WEIGHT + bTokens.size).coerceAtLeast(1.0)
            val uniq = HashSet<String>(tTokens.size + bTokens.size)
            uniq.addAll(tTokens)
            uniq.addAll(bTokens)
            for (tok in uniq) {
                df[tok] = (df[tok] ?: 0) + 1
            }
        }

        val nDocs = docs.size.toDouble()
        val avgDl = (totalLen / nDocs).coerceAtLeast(1.0)

        val bm25Scores = ArrayList<Pair<DotKnowledgeDoc, Double>>()
        val bigramScores = ArrayList<Pair<DotKnowledgeDoc, Double>>()

        val uniqueQTokens = qTokens.distinct()

        for (doc in docs) {
            val tTokens = docTitleTokens[doc.id].orEmpty()
            val bTokens = docBodyTokens[doc.id].orEmpty()
            val dl = (tTokens.size * TITLE_WEIGHT + bTokens.size).coerceAtLeast(1.0)

            // Channel 1: BM25
            var bm25 = 0.0
            if (uniqueQTokens.isNotEmpty()) {
                val tfMap = HashMap<String, Double>()
                for (tok in tTokens) tfMap[tok] = (tfMap[tok] ?: 0.0) + TITLE_WEIGHT
                for (tok in bTokens) tfMap[tok] = (tfMap[tok] ?: 0.0) + 1.0

                for (qt in uniqueQTokens) {
                    val tf = tfMap[qt] ?: 0.0
                    if (tf <= 0.0) continue
                    val docFreq = df[qt] ?: 0
                    val idf = ln(((nDocs - docFreq + 0.5) / (docFreq + 0.5)) + 1.0)
                    val denom = tf + BM25_K1 * (1.0 - BM25_B + BM25_B * (dl / avgDl))
                    bm25 += idf * ((tf * (BM25_K1 + 1.0)) / denom)
                }
            }
            if (bm25 > 0.0) bm25Scores.add(doc to bm25)

            // Channel 2: Bigram overlap + exact phrase bonus
            val normCombined = DotKnowledgeTokenizer.normalize("${doc.title}\n${doc.tags.joinToString(" ")}\n${doc.content}")
            val docGrams = DotKnowledgeTokenizer.charNgrams(normCombined)
            var overlap = 0
            for (g in qNgrams) {
                if (g in docGrams) overlap += 1
            }
            val recallRatio = if (qNgrams.isEmpty()) 0.0 else overlap.toDouble() / qNgrams.size.toDouble()
            val dice = if (qNgrams.isEmpty() || docGrams.isEmpty()) 0.0
            else (2.0 * overlap.toDouble()) / (qNgrams.size + docGrams.size).toDouble()
            val exactBonus = when {
                DotKnowledgeTokenizer.normalize(doc.title).contains(normQuery) -> 0.85
                normCombined.contains(normQuery) -> 0.45
                else -> 0.0
            }
            val bigramScore = recallRatio * 0.65 + dice * 0.35 + exactBonus
            if (bigramScore > 0.05) bigramScores.add(doc to bigramScore)
        }

        if (bm25Scores.isEmpty() && bigramScores.isEmpty()) return emptyList()

        val bm25Rank = bm25Scores.sortedByDescending { it.second }
            .mapIndexed { idx, (doc, _) -> doc.id to (idx + 1) }.toMap()
        val bigramRank = bigramScores.sortedByDescending { it.second }
            .mapIndexed { idx, (doc, _) -> doc.id to (idx + 1) }.toMap()

        val candidateIds = (bm25Rank.keys + bigramRank.keys).toSet()
        val docMap = docs.associateBy { it.id }

        return candidateIds.mapNotNull { id ->
            val doc = docMap[id] ?: return@mapNotNull null
            var rrf = 0.0
            bm25Rank[id]?.let { r -> rrf += 1.0 / (RRF_K + r) }
            bigramRank[id]?.let { r -> rrf += 1.0 / (RRF_K + r) }
            DotKnowledgeSearchHit(
                id = doc.id,
                title = doc.title,
                sourceKind = doc.sourceKind,
                snippet = extractSnippet(doc.content, cleanQuery, uniqueQTokens),
                score = rrf,
                updatedAt = doc.updatedAt,
                tags = doc.tags
            )
        }
            .sortedWith(compareByDescending<DotKnowledgeSearchHit> { it.score }.thenByDescending { it.updatedAt })
            .take(limit.coerceIn(1, 20))
    }

    private fun extractSnippet(content: String, rawQuery: String, queryTokens: List<String>): String {
        val compact = content.replace(Regex("\\s+"), " ").trim()
        if (compact.length <= SNIPPET_LEN) return compact
        val lower = compact.lowercase(Locale.ROOT)
        val needles = (listOf(rawQuery.trim().lowercase(Locale.ROOT)) + queryTokens).filter { it.isNotEmpty() }
        var matchIdx = -1
        for (needle in needles) {
            val found = lower.indexOf(needle)
            if (found >= 0) {
                matchIdx = found
                break
            }
        }
        if (matchIdx < 0) return compact.take(SNIPPET_LEN) + "…"
        val start = (matchIdx - 48).coerceAtLeast(0)
        val end = (start + SNIPPET_LEN).coerceAtMost(compact.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < compact.length) "…" else ""
        return "$prefix${compact.substring(start, end)}$suffix"
    }

    companion object {
        private const val BM25_K1 = 1.5
        private const val BM25_B = 0.75
        private const val TITLE_WEIGHT = 2.5
        private const val RRF_K = 60.0
        private const val SNIPPET_LEN = 180
        private const val MAX_DOC_CHARS = 48_000

        fun createAndroid(context: Context): DotLocalKnowledgeIndex {
            val backend = runCatching {
                SqliteKnowledgeBackend(context.applicationContext).also { it.count() }
            }.getOrElse {
                FileKnowledgeBackend(File(context.applicationContext.filesDir, "dot-local-knowledge-fallback.json"))
            }
            return DotLocalKnowledgeIndex(backend)
        }
    }
}
