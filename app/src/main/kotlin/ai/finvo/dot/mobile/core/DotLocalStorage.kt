package ai.finvo.dot.mobile.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class DotPendingShareCapture(
    val text: String,
    val source: String = "share_sheet",
    val attachments: List<DotOutgoingAttachment> = emptyList(),
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

enum class DotAppearancePreference(val raw: String, val label: String) {
    LIGHT("light", "日光宣纸"),
    DARK("dark", "深夜书房"),
    SYSTEM("system", "跟随系统");

    companion object {
        fun fromRaw(raw: String?): DotAppearancePreference =
            entries.firstOrNull { it.raw == raw } ?: LIGHT
    }
}

class DotOfflineOutboxStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val retentionMs = 24L * 60L * 60L * 1000L

    fun loadItems(): List<DotOfflineOutboxItem> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        val items = try {
            json.decodeFromString<List<DotOfflineOutboxItem>>(file.readText())
        } catch (_: Exception) {
            emptyList()
        }
        val cutoff = System.currentTimeMillis() - retentionMs
        items.filter { it.createdAtEpochMs >= cutoff }
    }

    fun enqueue(item: DotOfflineOutboxItem): List<DotOfflineOutboxItem> = synchronized(lock) {
        val current = loadItems().toMutableList()
        current.add(item)
        saveItems(current)
        current
    }

    fun removeItems(ids: Set<String>) = synchronized(lock) {
        val remaining = loadItems().filter { it.id !in ids }
        saveItems(remaining)
    }

    fun clearAll() = synchronized(lock) {
        saveItems(emptyList())
    }

    private fun saveItems(items: List<DotOfflineOutboxItem>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(items))
        tmp.renameTo(file)
    }
}

class DotLocalStorage(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("dot_android_state", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val outbox = DotOfflineOutboxStore(File(context.filesDir, "dot-offline-outbox.json"))
    val standaloneStore = DotStandaloneLocalStore(File(context.filesDir, "stage19-solo-state.json"))
    private val snapshotFile = File(context.filesDir, "dot-cached-snapshot.json")
    private val pendingShareFile = File(context.filesDir, "dot-pending-share-capture.json")

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean("dot.onboarding.completed", false)
        set(v) = prefs.edit().putBoolean("dot.onboarding.completed", v).apply()

    var appearanceRaw: String
        get() = prefs.getString("dot.appearance.preference", DotAppearancePreference.LIGHT.raw)
            ?: DotAppearancePreference.LIGHT.raw
        set(v) = prefs.edit().putString("dot.appearance.preference", v).apply()

    var hasGrantedAIConsent: Boolean
        get() = prefs.getBoolean("dot.ai.consent.v1", false)
        set(v) = prefs.edit().putBoolean("dot.ai.consent.v1", v).apply()

    var localInterruptLevel: String
        get() = prefs.getString("dot.local.interrupt.level", "decision_only") ?: "decision_only"
        set(v) = prefs.edit().putString("dot.local.interrupt.level", v).apply()

    var hasEnabledCalendarSync: Boolean
        get() = prefs.getBoolean("dot.android.calendar.sync", false)
        set(v) = prefs.edit().putBoolean("dot.android.calendar.sync", v).apply()

    var liveGuardEnabled: Boolean
        get() = prefs.getBoolean("dot.android.live_guard", false)
        set(v) = prefs.edit().putBoolean("dot.android.live_guard", v).apply()

    var lastNotifiedProactiveId: String?
        get() = prefs.getString("dot.android.last_notified_proactive_id", null)
        set(v) = prefs.edit().putString("dot.android.last_notified_proactive_id", v).apply()

    fun getOrCreateDevicePushToken(): String {
        val existing = prefs.getString("dot.android.device_token", null)
        if (!existing.isNullOrBlank()) return existing
        val created = "android-${UUID.randomUUID().toString().replace("-", "")}"
        prefs.edit().putString("dot.android.device_token", created).apply()
        return created
    }

    fun loadConnection(): DotSavedConnection? {
        val raw = prefs.getString("dot.saved.connection", null) ?: return null
        return try {
            json.decodeFromString<DotSavedConnection>(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun saveConnection(conn: DotSavedConnection) {
        prefs.edit().putString("dot.saved.connection", json.encodeToString(conn)).apply()
    }

    fun clearConnection() {
        prefs.edit().remove("dot.saved.connection").apply()
    }

    fun loadMultiHostStore(): DotMultiHostStorePayload {
        val raw = prefs.getString("dot.saved.connections.v1", null)
        if (!raw.isNullOrBlank()) {
            val decoded = runCatching { json.decodeFromString<DotMultiHostStorePayload>(raw) }.getOrNull()
            if (decoded != null) return decoded
        }
        val legacy = loadConnection()
        return if (legacy != null) {
            DotMultiHostStorePayload(
                connections = listOf(legacy),
                activeHostId = legacy.stableHostId,
                autoFailoverEnabled = true
            )
        } else {
            DotMultiHostStorePayload()
        }
    }

    fun saveMultiHostStore(payload: DotMultiHostStorePayload) {
        prefs.edit().putString("dot.saved.connections.v1", json.encodeToString(payload)).apply()
        val active = payload.activeConnection
        if (active != null) {
            saveConnection(active)
        } else {
            clearConnection()
        }
    }

    fun clearAllHosts() {
        prefs.edit()
            .remove("dot.saved.connections.v1")
            .remove("dot.saved.connection")
            .apply()
    }

    fun loadStandaloneEndpoint(): DotStandaloneEndpointConfig {
        val raw = prefs.getString("dot.standalone.endpoint", null) ?: return DotStandaloneEndpointConfig()
        return runCatching { json.decodeFromString<DotStandaloneEndpointConfig>(raw) }
            .getOrDefault(DotStandaloneEndpointConfig())
    }

    fun saveStandaloneEndpoint(config: DotStandaloneEndpointConfig) {
        prefs.edit().putString("dot.standalone.endpoint", json.encodeToString(config)).apply()
    }

    fun clearStandaloneEndpoint() {
        prefs.edit().remove("dot.standalone.endpoint").apply()
    }

    fun loadVaultSecrets(): List<DotVaultSecretEntry> {
        val raw = prefs.getString("dot.standalone.vault.secrets.v1", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DotVaultSecretEntry>>(raw) }
            .getOrDefault(emptyList())
    }

    fun saveVaultSecrets(entries: List<DotVaultSecretEntry>) {
        prefs.edit().putString("dot.standalone.vault.secrets.v1", json.encodeToString(entries)).apply()
    }

    fun upsertVaultSecret(entry: DotVaultSecretEntry) {
        val norm = entry.normalized()
        val current = loadVaultSecrets().toMutableList()
        val idx = current.indexOfFirst { it.id == norm.id }
        if (idx >= 0) current[idx] = norm else current.add(0, norm)
        saveVaultSecrets(current)
    }

    fun deleteVaultSecret(id: String) {
        val target = DotVaultSecurityGuard.sanitizeAlias(id)
        saveVaultSecrets(loadVaultSecrets().filter { it.id != target && it.id != id })
    }

    fun loadSnapshot(): DotDashboardSnapshot? {
        if (!snapshotFile.exists()) return null
        return try {
            json.decodeFromString<DotDashboardSnapshot>(snapshotFile.readText())
        } catch (_: Exception) {
            null
        }
    }

    fun saveSnapshot(snapshot: DotDashboardSnapshot) {
        try {
            snapshotFile.parentFile?.mkdirs()
            val tmp = File(snapshotFile.parentFile, "${snapshotFile.name}.tmp")
            tmp.writeText(json.encodeToString(snapshot))
            tmp.renameTo(snapshotFile)
        } catch (_: Exception) {
            // Non-fatal cache error
        }
    }

    fun savePendingShareCapture(capture: DotPendingShareCapture) {
        runCatching {
            pendingShareFile.parentFile?.mkdirs()
            val tmp = File(pendingShareFile.parentFile, "${pendingShareFile.name}.tmp")
            tmp.writeText(json.encodeToString(capture))
            tmp.renameTo(pendingShareFile)
        }
    }

    fun consumePendingShareCapture(): DotPendingShareCapture? {
        if (!pendingShareFile.exists()) return null
        val loaded = runCatching {
            json.decodeFromString<DotPendingShareCapture>(pendingShareFile.readText())
        }.getOrNull()
        runCatching { pendingShareFile.delete() }
        // Expire stale pending captures older than 5 minutes
        if (loaded != null && (System.currentTimeMillis() - loaded.createdAtEpochMs) > 5 * 60 * 1000L) {
            return null
        }
        return loaded
    }
}
