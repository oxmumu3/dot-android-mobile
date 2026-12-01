package ai.finvo.dot.mobile.core

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.finvo.dot.mobile.system.AndroidCalendarSyncManager
import ai.finvo.dot.mobile.system.DotDiscoveredComputer
import ai.finvo.dot.mobile.system.DotLiveGuardService
import ai.finvo.dot.mobile.system.DotNotificationHelper
import ai.finvo.dot.mobile.system.DotNsdDiscovery
import ai.finvo.dot.mobile.system.DotProactiveWorker
import ai.finvo.dot.mobile.system.DotTodayAppWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID

enum class DotMainTab(val title: String) {
    TODAY("今天"),
    DOSSIERS("在办"),
    MEMORY("记忆"),
    CONNECT("连接")
}

data class DotUndoBannerState(
    val message: String,
    val undoToken: String? = null,
    val localUndoAction: (suspend () -> Unit)? = null
)

data class DotPendingConsentCommand(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val source: String,
    val confirmTierC: String? = null,
    val sessionId: String? = null,
    val scheduleItemId: String? = null,
    val attachments: List<DotOutgoingAttachment> = emptyList(),
    val replyToMessageId: String? = null
)

data class DotChatEntry(
    val source: String,
    val prefill: String,
    val scheduleItemId: String? = null,
    val title: String? = null,
    val detail: String? = null,
    val replies: List<String> = emptyList(),
    val targetMessageId: String? = null
)

data class DotLiveStreamState(
    val requestId: String,
    val toolSteps: List<DotAgentToolStep> = emptyList(),
    val text: String = "",
    val widgets: List<DotUIWidget> = emptyList()
)

data class DotPhonePermissionsSnapshot(
    val calendarReadGranted: Boolean = false,
    val calendarWriteGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val liveGuardEnabled: Boolean = false
)

data class DotStagedLocalDocument(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

data class DotUiState(
    val hasCompletedOnboarding: Boolean = false,
    val onboardingStep: Int = 1,
    val appearance: DotAppearancePreference = DotAppearancePreference.LIGHT,
    val hasGrantedAIConsent: Boolean = false,
    val selectedTab: DotMainTab = DotMainTab.TODAY,
    val snapshot: DotDashboardSnapshot = DotDashboardSnapshot.soloDefault(),
    val savedConnection: DotSavedConnection? = null,
    val savedConnections: List<DotSavedConnection> = emptyList(),
    val activeHostId: String? = null,
    val autoFailoverEnabled: Boolean = true,
    val hostStatuses: Map<String, DotHostLiveStatus> = emptyMap(),
    val standbyApprovalAlert: DotHostLiveStatus? = null,
    val superProductivityStatus: DotSuperProductivityStatus? = null,
    val activeBaseUrl: String? = null,
    val routeKind: DotRouteKind = DotRouteKind.SOLO,
    val isBusy: Boolean = false,
    val isReconnecting: Boolean = false,
    val isSendingCommand: Boolean = false,
    val isUpdatingProactiveSettings: Boolean = false,
    val liveStreamState: DotLiveStreamState? = null,
    val statusHint: String? = null,
    val pinPromptFeedback: String? = null,
    val undoBanner: DotUndoBannerState? = null,
    val activeTierCProposal: DotTierCProposal? = null,
    val pendingConsentCommand: DotPendingConsentCommand? = null,
    val showChatDrawer: Boolean = false,
    val chatAutoFocus: Boolean = false,
    val chatAutoStartDictation: Boolean = false,
    val chatEntry: DotChatEntry? = null,
    val activeReplyToMessageId: String? = null,
    val navigationDossier: DotDossier? = null,
    val readerDossier: DotDossier? = null,
    val offlineOutboxCount: Int = 0,
    val sessionStreams: Map<String, DotLiveStreamState> = emptyMap(),
    val sessionErrors: Map<String, String> = emptyMap(),
    val sessionDetails: Map<String, DotDossier> = emptyMap(),
    val pendingSessionMessages: Map<String, DotChatMessage> = emptyMap(),
    val connectorLedger: DotConnectorsResponse? = null,
    val busyDesktopControlIds: Set<String> = emptySet(),
    val discoveredComputers: List<DotDiscoveredComputer> = emptyList(),
    val phonePermissions: DotPhonePermissionsSnapshot = DotPhonePermissionsSnapshot(),
    val attachmentCacheVersion: Int = 0,
    val dossiersScope: String = "curated",
    val allSessions: List<DotDossier> = emptyList(),
    val allSessionsTotalCount: Int? = null,
    val isLoadingAllSessions: Boolean = false,
    val acceptingProposalIds: Set<String> = emptySet(),
    val acceptedProposalIds: Set<String> = emptySet(),
    val outputArchive: List<DotOutputItem> = emptyList(),
    val isLoadingOutputArchive: Boolean = false,
    val readerOutputItem: DotOutputItem? = null,
    val isLoadingOutputDetail: Boolean = false,
    val selectedMicroCard: DotMicroCard? = null,
    val refreshingMicroCardIds: Set<String> = emptySet(),
    val standaloneConfig: DotStandaloneEndpointConfig = DotStandaloneEndpointConfig(),
    val executingActionIds: Set<String> = emptySet(),
    val speakingMessageId: String? = null,
    val stagedLocalDocument: DotStagedLocalDocument? = null,
    val mountedFolders: List<DotMountedFolder> = emptyList(),
    val knowledgeDocCount: Int = 0,
    val vaultSecretSummaries: List<DotVaultSecretSummary> = emptyList()
)

class DotStoreViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val storage = DotLocalStorage(appContext)
    val workspaceFolderManager = DotWorkspaceFolderManager(appContext)
    val knowledgeIndex = DotLocalKnowledgeIndex.createAndroid(appContext)
    private val standaloneSSEClient = DotStandaloneSSEClient()
    private val vaultHttpClient = DotVaultHttpClient()
    private var ttsMediaPlayer: MediaPlayer? = null
    private val api = DotApiClient()
    private val calendarManager = AndroidCalendarSyncManager(appContext)
    val deviceHub = ai.finvo.dot.mobile.system.DeviceConnectorHub(appContext, calendarManager, storage, vaultHttpClient)
    private val deviceClientId: String by lazy {
        val prefs = appContext.getSharedPreferences("dot_device_connectors", android.content.Context.MODE_PRIVATE)
        prefs.getString("client_id", null)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("client_id", it).apply()
        }
    }
    val nsdDiscovery = DotNsdDiscovery(appContext)

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<DotUiState> = _uiState.asStateFlow()

    private val attachmentDataCache = LinkedHashMap<String, ByteArray>()
    private val pendingRows = HashSet<String>()
    private var sseJob: Job? = null
    private var reconnectJob: Job? = null
    private var lanUpgradeLoopJob: Job? = null
    private var presenceHeartbeatJob: Job? = null
    private var postInterruptPollJob: Job? = null
    private var undoDismissJob: Job? = null
    private var statusDismissJob: Job? = null
    private var networkCallbackRegistered = false
    private var isAppActive = true
    private var isLanUpgradeInFlight = false
    private var isBootstrapping = false
    private var isReconnectInFlight = false
    private var lastReconnectStartedAtMs = 0L
    private var reconnectGeneration = 0

    init {
        viewModelScope.launch {
            nsdDiscovery.discovered.collect { list ->
                _uiState.update { it.copy(discoveredComputers = list) }
                val conn = _uiState.value.savedConnection ?: return@collect
                val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(conn.token)
                val matching = list.firstOrNull { it.fingerprint == null || it.fingerprint == expectedFp }
                if (matching != null) {
                    if (_uiState.value.routeKind == DotRouteKind.OFFLINE_QUEUE || _uiState.value.activeBaseUrl == null) {
                        reconnectAndRefresh(silent = true)
                    } else if (_uiState.value.routeKind == DotRouteKind.REMOTE) {
                        attemptLanHotUpgradeIfNeeded(listOf(matching.baseUrl))
                    }
                }
            }
        }
    }

    private fun loadInitialState(): DotUiState {
        val multi = storage.loadMultiHostStore()
        val conn = multi.activeConnection
        val cachedSnap = storage.loadSnapshot() ?: DotDashboardSnapshot.soloDefault()
        val fixedRhythm = cachedSnap.rhythm.copy(
            interruptLevel = cachedSnap.rhythm.interruptLevel ?: storage.localInterruptLevel
        )
        val hydrated = mergeLocalStandaloneArtifacts(cachedSnap.copy(rhythm = fixedRhythm))
        return DotUiState(
            hasCompletedOnboarding = storage.hasCompletedOnboarding,
            appearance = DotAppearancePreference.fromRaw(storage.appearanceRaw),
            hasGrantedAIConsent = storage.hasGrantedAIConsent,
            snapshot = hydrated,
            savedConnection = conn,
            savedConnections = multi.connections,
            activeHostId = multi.activeHostId ?: conn?.stableHostId,
            autoFailoverEnabled = multi.autoFailoverEnabled,
            routeKind = if (conn == null) DotRouteKind.SOLO else DotRouteKind.OFFLINE_QUEUE,
            offlineOutboxCount = storage.outbox.loadItems().size,
            phonePermissions = currentPhonePermissions(),
            standaloneConfig = storage.loadStandaloneEndpoint(),
            mountedFolders = workspaceFolderManager.listMountedFolders(),
            knowledgeDocCount = runCatching { knowledgeIndex.count() }.getOrDefault(0),
            vaultSecretSummaries = storage.loadVaultSecrets().map { it.summary() }
        )
    }

    private var standbyWatchdogJob: Job? = null

    private fun persistMultiHost(payload: DotMultiHostStorePayload) {
        storage.saveMultiHostStore(payload)
        _uiState.update {
            it.copy(
                savedConnections = payload.connections,
                activeHostId = payload.activeHostId,
                autoFailoverEnabled = payload.autoFailoverEnabled,
                savedConnection = payload.activeConnection
            )
        }
    }

    private fun upsertSavedConnection(connection: DotSavedConnection, makeActive: Boolean = false) {
        val cur = _uiState.value
        val updated = DotMultiHostStorePayload(
            connections = cur.savedConnections,
            activeHostId = cur.activeHostId,
            autoFailoverEnabled = cur.autoFailoverEnabled
        ).upsert(connection, makeActive = makeActive)
        persistMultiHost(updated)
    }

    fun setAutoFailoverEnabled(enabled: Boolean) {
        val cur = _uiState.value
        persistMultiHost(
            DotMultiHostStorePayload(
                connections = cur.savedConnections,
                activeHostId = cur.activeHostId,
                autoFailoverEnabled = enabled
            )
        )
    }

    fun setPrimaryHost(hostId: String) {
        val cur = _uiState.value
        val updated = DotMultiHostStorePayload(
            connections = cur.savedConnections,
            activeHostId = cur.activeHostId,
            autoFailoverEnabled = cur.autoFailoverEnabled
        ).setPrimary(hostId)
        persistMultiHost(updated)
        updated.connections.firstOrNull()?.deviceName?.let { name ->
            showStatusHint("已将「$name」设为首选主力电脑")
        }
    }

    suspend fun switchActiveHost(hostId: String) {
        val target = _uiState.value.savedConnections.firstOrNull { it.stableHostId == hostId } ?: return
        if (_uiState.value.activeHostId == hostId &&
            (_uiState.value.routeKind == DotRouteKind.LAN || _uiState.value.routeKind == DotRouteKind.REMOTE)
        ) return
        sseJob?.cancel()
        val cur = _uiState.value
        persistMultiHost(
            DotMultiHostStorePayload(
                connections = cur.savedConnections,
                activeHostId = hostId,
                autoFailoverEnabled = cur.autoFailoverEnabled
            )
        )
        _uiState.update {
            it.copy(
                connectorLedger = null,
                sessionDetails = emptyMap(),
                sessionStreams = emptyMap(),
                standbyApprovalAlert = if (it.standbyApprovalAlert?.hostId == hostId) null else it.standbyApprovalAlert
            )
        }
        reconnectAndRefresh(usingConn = target, silent = false)
        startStandbyHostWatchdogs()
    }

    fun removeHost(hostId: String) {
        val cur = _uiState.value
        val removingActive = cur.activeHostId == hostId || cur.savedConnection?.stableHostId == hostId
        val updated = DotMultiHostStorePayload(
            connections = cur.savedConnections,
            activeHostId = cur.activeHostId,
            autoFailoverEnabled = cur.autoFailoverEnabled
        ).remove(hostId)
        persistMultiHost(updated)
        _uiState.update {
            it.copy(
                hostStatuses = it.hostStatuses - hostId,
                standbyApprovalAlert = if (it.standbyApprovalAlert?.hostId == hostId) null else it.standbyApprovalAlert
            )
        }
        if (updated.connections.isEmpty()) {
            disconnectComputer()
            return
        }
        if (removingActive) {
            val next = updated.activeConnection
            sseJob?.cancel()
            if (next != null) {
                viewModelScope.launch {
                    reconnectAndRefresh(usingConn = next, silent = false)
                    startStandbyHostWatchdogs()
                }
            }
        } else {
            startStandbyHostWatchdogs()
        }
    }

    suspend fun refreshAllHostStatuses() {
        val connections = _uiState.value.savedConnections
        if (connections.isEmpty()) {
            _uiState.update { it.copy(hostStatuses = emptyMap(), standbyApprovalAlert = null) }
            return
        }
        val cellularOnly = isCellularOnlyNetwork()
        val nsdList = _uiState.value.discoveredComputers
        val activeId = _uiState.value.activeHostId ?: _uiState.value.savedConnection?.stableHostId
        val probed = coroutineScope {
            connections.map { conn ->
                async {
                    val fp = conn.stableHostId
                    val lanUrls = if (cellularOnly) emptyList() else nsdList
                        .filter { it.fingerprint == null || it.fingerprint == fp }
                        .map { it.baseUrl }
                    api.probeHostLiveStatus(conn, lanUrls, preferRemoteFirst = cellularOnly)
                }
            }.map { it.await() }
        }
        val map = _uiState.value.hostStatuses.toMutableMap()
        probed.forEach { map[it.hostId] = it }
        val alert = connections
            .filter { it.stableHostId != activeId }
            .mapNotNull { map[it.stableHostId] }
            .firstOrNull { it.reachable && it.pendingApprovalCount > 0 }
        _uiState.update { it.copy(hostStatuses = map, standbyApprovalAlert = alert) }
    }

    fun startStandbyHostWatchdogs() {
        standbyWatchdogJob?.cancel()
        if (_uiState.value.savedConnections.size <= 1) {
            _uiState.update { it.copy(standbyApprovalAlert = null) }
            return
        }
        standbyWatchdogJob = viewModelScope.launch {
            while (isActive) {
                runCatching { refreshAllHostStatuses() }
                delay(25_000L)
            }
        }
    }

    suspend fun refreshSuperProductivityStatus(probe: Boolean = true) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        val res = runCatching { api.fetchSuperProductivityStatus(base, token, probe) }.getOrNull()
        _uiState.update { it.copy(superProductivityStatus = res) }
    }

    suspend fun configureSuperProductivity(
        spBaseUrl: String?,
        spToken: String?,
        enabled: Boolean? = true,
        clear: Boolean = false
    ): String {
        val base = _uiState.value.activeBaseUrl ?: return "请先连上电脑后再配置 Super Productivity"
        val token = _uiState.value.savedConnection?.token ?: return "请先连上电脑后再配置 Super Productivity"
        return try {
            val res = api.configureSuperProductivity(base, token, spBaseUrl, spToken, enabled, clear)
            _uiState.update { it.copy(superProductivityStatus = res) }
            refreshConnectors()
            when {
                clear -> "已清除 Super Productivity 配置"
                res.reachable -> if (res.authRequired) "已连通接口，但需要填入 Access Token" else "Super Productivity 已连接就绪"
                else -> res.probeError ?: "配置已保存，请确认电脑端 Super Productivity 已开启 Local REST API"
            }
        } catch (e: Exception) {
            e.message ?: "Super Productivity 配置失败"
        }
    }

    private fun currentPhonePermissions(): DotPhonePermissionsSnapshot = DotPhonePermissionsSnapshot(
        calendarReadGranted = calendarManager.hasReadPermission(),
        calendarWriteGranted = calendarManager.hasWritePermission(),
        notificationsGranted = DotNotificationHelper.hasPermission(appContext),
        liveGuardEnabled = storage.liveGuardEnabled
    )

    fun refreshPhonePermissions() {
        _uiState.update { it.copy(phonePermissions = currentPhonePermissions()) }
    }

    private fun isCellularOnlyNetwork(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun bootstrapOnLaunch(silent: Boolean = false) {
        if (isBootstrapping) return
        refreshPhonePermissions()
        registerNetworkCallbackIfNeeded()
        val conn = _uiState.value.savedConnection
        if (conn == null) {
            nsdDiscovery.stopSearching()
            _uiState.update { it.copy(routeKind = DotRouteKind.SOLO) }
            return
        }
        nsdDiscovery.startSearching()
        startLanUpgradeLoopIfNeeded()
        DotProactiveWorker.schedule(appContext)
        isBootstrapping = true
        viewModelScope.launch {
            try {
                reconnectAndRefresh(conn, silent = silent)
                syncAuthorizedCalendarSilentlyIfConnected()
                registerAndroidDeviceIfPaired()
                syncPresenceHeartbeat()
            } finally {
                isBootstrapping = false
            }
        }
    }

    fun onAppForegrounded() {
        isAppActive = true
        refreshLocalCapabilitiesState()
        val now = System.currentTimeMillis()
        if (isBootstrapping || isReconnectInFlight || (now - lastReconnectStartedAtMs) <= 2_500L) {
            if (_uiState.value.routeKind == DotRouteKind.REMOTE) {
                viewModelScope.launch { attemptLanHotUpgradeIfNeeded() }
            }
            return
        }
        val s = _uiState.value
        val alreadyConnected = s.activeBaseUrl != null &&
            (s.routeKind == DotRouteKind.LAN || s.routeKind == DotRouteKind.REMOTE)
        bootstrapOnLaunch(silent = alreadyConnected)
    }

    fun onAppBackgrounded() {
        isAppActive = false
        lanUpgradeLoopJob?.cancel()
        lanUpgradeLoopJob = null
        stopPresenceHeartbeat(sendInactive = true)
    }

    private fun canSafelyHotUpgradeRoute(): Boolean {
        val s = _uiState.value
        return isAppActive &&
            s.routeKind == DotRouteKind.REMOTE &&
            !s.isReconnecting &&
            !isLanUpgradeInFlight &&
            !s.isSendingCommand &&
            s.liveStreamState == null &&
            s.sessionStreams.isEmpty()
    }

    private fun startLanUpgradeLoopIfNeeded() {
        if (_uiState.value.savedConnection == null || lanUpgradeLoopJob?.isActive == true) return
        lanUpgradeLoopJob = viewModelScope.launch {
            while (true) {
                delay(30_000L)
                if (_uiState.value.routeKind == DotRouteKind.REMOTE) {
                    attemptLanHotUpgradeIfNeeded()
                }
            }
        }
    }

    private suspend fun attemptLanHotUpgradeIfNeeded(extraLanUrls: List<String> = emptyList()) {
        if (!canSafelyHotUpgradeRoute()) return
        val target = _uiState.value.savedConnection ?: return
        isLanUpgradeInFlight = true
        try {
            val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(target.token)
            val nsdCandidates = _uiState.value.discoveredComputers
                .filter { it.fingerprint == null || it.fingerprint == expectedFp }
                .map { it.baseUrl }
            val upgraded = api.probeLanUpgrade(target, extraLanUrls + nsdCandidates) ?: return
            if (!canSafelyHotUpgradeRoute()) return
            storage.saveConnection(upgraded.healedConnection)
            _uiState.update {
                it.copy(
                    savedConnection = upgraded.healedConnection,
                    activeBaseUrl = upgraded.baseUrl,
                    routeKind = DotRouteKind.LAN
                )
            }
            startLiveEventStream(upgraded.baseUrl, upgraded.healedConnection.token)
        } finally {
            isLanUpgradeInFlight = false
        }
    }

    private fun syncPresenceHeartbeat() {
        val s = _uiState.value
        val base = s.activeBaseUrl
        val token = s.savedConnection?.token
        if (!isAppActive || !s.showChatDrawer || base.isNullOrBlank() || token.isNullOrBlank()) {
            stopPresenceHeartbeat(sendInactive = true)
            return
        }
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = viewModelScope.launch {
            while (true) {
                val cur = _uiState.value
                val curBase = cur.activeBaseUrl
                val curToken = cur.savedConnection?.token
                if (!isAppActive || !cur.showChatDrawer || curBase.isNullOrBlank() || curToken.isNullOrBlank()) {
                    break
                }
                api.sendPresence(curBase, curToken, deviceClientId, platform = "android", surface = "chat", active = true)
                delay(20_000L)
            }
        }
    }

    private fun stopPresenceHeartbeat(sendInactive: Boolean) {
        val wasRunning = presenceHeartbeatJob != null
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = null
        if (!sendInactive || !wasRunning) return
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            api.sendPresence(base, token, deviceClientId, platform = "android", surface = "chat", active = false)
        }
    }

    fun dismissBackgroundFailureBanner() {
        val stage = _uiState.value.snapshot.backgroundHealthBanner?.stage
        _uiState.update { it.copy(snapshot = it.snapshot.copy(backgroundHealthBanner = null)) }
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching { api.dismissBackgroundFailure(base, token, stage) }
                .getOrNull()?.snapshot?.let { applySnapshot(it) }
        }
    }

    private fun registerNetworkCallbackIfNeeded() {
        if (networkCallbackRegistered) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val conn = _uiState.value.savedConnection ?: return
                    val route = _uiState.value.routeKind
                    if (route == DotRouteKind.OFFLINE_QUEUE) {
                        reconnectJob?.cancel()
                        reconnectJob = viewModelScope.launch {
                            delay(650)
                            reconnectAndRefresh(conn, silent = true)
                        }
                    } else if (route == DotRouteKind.REMOTE) {
                        reconnectJob?.cancel()
                        reconnectJob = viewModelScope.launch {
                            delay(650)
                            attemptLanHotUpgradeIfNeeded()
                        }
                    }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        _uiState.value.savedConnection != null &&
                        _uiState.value.routeKind == DotRouteKind.REMOTE
                    ) {
                        viewModelScope.launch {
                            delay(500)
                            attemptLanHotUpgradeIfNeeded()
                        }
                    }
                }
            })
            networkCallbackRegistered = true
        }
    }

    suspend fun reconnectAndRefresh(usingConn: DotSavedConnection? = null, silent: Boolean = false) {
        val target = usingConn ?: _uiState.value.savedConnection ?: run {
            _uiState.update { it.copy(routeKind = DotRouteKind.SOLO) }
            return
        }
        if (usingConn == null && isReconnectInFlight && silent) {
            return
        }
        reconnectGeneration += 1
        val myGen = reconnectGeneration
        isReconnectInFlight = true
        lastReconnectStartedAtMs = System.currentTimeMillis()
        if (!silent || (_uiState.value.activeBaseUrl == null && _uiState.value.routeKind != DotRouteKind.OFFLINE_QUEUE)) {
            _uiState.update { it.copy(isReconnecting = true) }
        }
        try {
            val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(target.token)
            val cellularOnly = isCellularOnlyNetwork()
            val nsdCandidates = if (cellularOnly) {
                emptyList()
            } else {
                _uiState.value.discoveredComputers
                    .filter { it.fingerprint == null || it.fingerprint == expectedFp }
                    .map { it.baseUrl }
            }
            val resolved = api.resolveReachableEndpoint(target, nsdCandidates, preferRemoteFirst = cellularOnly)
            if (myGen != reconnectGeneration) return
            if (resolved == null) {
                val failedId = target.stableHostId
                _uiState.update {
                    it.copy(
                        hostStatuses = it.hostStatuses + (failedId to DotHostLiveStatus(
                            hostId = failedId,
                            deviceName = target.deviceName,
                            reachable = false,
                            routeKind = DotRouteKind.OFFLINE_QUEUE,
                            activeBaseUrl = null,
                            lastCheckedAtEpochMs = System.currentTimeMillis()
                        ))
                    )
                }
                val cur = _uiState.value
                if (usingConn == null && cur.autoFailoverEnabled && cur.savedConnections.size > 1) {
                    val backups = cur.savedConnections.filter { it.stableHostId != failedId }
                    for (backup in backups) {
                        val bFp = backup.stableHostId
                        val bNsd = if (cellularOnly) emptyList() else cur.discoveredComputers
                            .filter { it.fingerprint == null || it.fingerprint == bFp }
                            .map { it.baseUrl }
                        val backupHit = api.resolveReachableEndpoint(backup, bNsd, preferRemoteFirst = cellularOnly)
                        if (myGen != reconnectGeneration) return
                        if (backupHit != null) {
                            sseJob?.cancel()
                            upsertSavedConnection(backupHit.healedConnection, makeActive = true)
                            _uiState.update {
                                it.copy(
                                    activeBaseUrl = backupHit.baseUrl,
                                    routeKind = backupHit.route,
                                    hostStatuses = it.hostStatuses + (bFp to DotHostLiveStatus(
                                        hostId = bFp,
                                        deviceName = backupHit.healedConnection.deviceName,
                                        reachable = true,
                                        routeKind = backupHit.route,
                                        activeBaseUrl = backupHit.baseUrl,
                                        lastCheckedAtEpochMs = System.currentTimeMillis()
                                    ))
                                )
                            }
                            showStatusHint("「${target.deviceName}」当前离线，已自动切至「${backupHit.healedConnection.deviceName}」")
                            runCatching { api.fetchBootstrap(backupHit.baseUrl, backupHit.healedConnection.token) }
                                .getOrNull()?.snapshot?.let { applySnapshot(it) }
                            refreshConnectors()
                            startLiveEventStream(backupHit.baseUrl, backupHit.healedConnection.token)
                            startStandbyHostWatchdogs()
                            return
                        }
                    }
                }
                _uiState.update { it.copy(activeBaseUrl = null, routeKind = DotRouteKind.OFFLINE_QUEUE) }
                startStandbyHostWatchdogs()
                return
            }
            upsertSavedConnection(resolved.healedConnection, makeActive = true)
            _uiState.update {
                it.copy(
                    activeBaseUrl = resolved.baseUrl,
                    routeKind = resolved.route,
                    hostStatuses = it.hostStatuses + (resolved.healedConnection.stableHostId to DotHostLiveStatus(
                        hostId = resolved.healedConnection.stableHostId,
                        deviceName = resolved.healedConnection.deviceName,
                        reachable = true,
                        routeKind = resolved.route,
                        activeBaseUrl = resolved.baseUrl,
                        lastCheckedAtEpochMs = System.currentTimeMillis()
                    ))
                )
            }
            startStandbyHostWatchdogs()

            // Flush offline queue first
            val pending = storage.outbox.loadItems()
            for (batch in pending.chunked(50)) {
                val flushed = runCatching {
                    api.flushOfflineQueueWithReceipts(resolved.baseUrl, resolved.healedConnection.token, batch)
                }.getOrNull() ?: break
                if (myGen != reconnectGeneration) return
                storage.outbox.removeItems(flushed.acknowledgedIds ?: batch.map { it.id }.toSet())
                _uiState.update { it.copy(offlineOutboxCount = storage.outbox.loadItems().size) }
                flushed.snapshot?.let { applySnapshot(it) }
            }

            // Stage 19: Idempotently merge standalone local memories & documents into Mac SSOT
            mergeStandaloneDataToMacIfNeeded(resolved.baseUrl, resolved.healedConnection.token)

            val boot = api.fetchBootstrap(resolved.baseUrl, resolved.healedConnection.token)
            if (myGen != reconnectGeneration) return
            boot.connection?.let { meta ->
                val mergedLan = DotApiClient.endpointCandidates(
                    resolved.healedConnection.lanUrl,
                    listOfNotNull(meta.lanUrl) + (meta.lanUrls.orEmpty()) + (resolved.healedConnection.lanUrls.orEmpty())
                )
                val enriched = resolved.healedConnection.copy(
                    deviceName = meta.deviceName.ifBlank { resolved.healedConnection.deviceName },
                    port = meta.port,
                    lanUrl = mergedLan.firstOrNull(),
                    lanUrls = mergedLan,
                    remoteUrl = meta.remoteUrl ?: resolved.healedConnection.remoteUrl,
                    tailscaleUrl = meta.tailscaleUrl ?: resolved.healedConnection.tailscaleUrl,
                    tailscaleUrls = meta.tailscaleUrls ?: resolved.healedConnection.tailscaleUrls,
                    rendezvousTopic = meta.rendezvousTopic ?: resolved.healedConnection.rendezvousTopic
                )
                storage.saveConnection(enriched)
                _uiState.update { it.copy(savedConnection = enriched) }
            }
            boot.snapshot?.let { applySnapshot(it) }
            refreshConnectors()
            if (_uiState.value.dossiersScope == "all") {
                refreshAllSessions(silent = true)
            }
            startLiveEventStream(resolved.baseUrl, resolved.healedConnection.token)
        } catch (_: DotApiException.Unauthorized) {
            if (myGen != reconnectGeneration) return
            showStatusHint("电脑配对凭证已刷新，请重新输入 6 位配对码")
            _uiState.update { it.copy(routeKind = DotRouteKind.OFFLINE_QUEUE) }
        } catch (_: Exception) {
            if (myGen != reconnectGeneration) return
            _uiState.update { it.copy(routeKind = DotRouteKind.OFFLINE_QUEUE) }
        } finally {
            if (myGen == reconnectGeneration) {
                _uiState.update { it.copy(isReconnecting = false) }
                isReconnectInFlight = false
            }
        }
    }

    private fun startLiveEventStream(baseUrl: String, token: String) {
        sseJob?.cancel()
        sseJob = viewModelScope.launch {
            syncDeviceCapabilitiesToBridge(baseUrl, token)
            while (true) {
                var hadAuthError = false
                api.subscribeEvents(
                    baseUrl = baseUrl,
                    token = token,
                    clientId = deviceClientId,
                    deviceName = android.os.Build.MODEL ?: "Android",
                    appVersion = ai.finvo.dot.mobile.BuildConfig.VERSION_NAME,
                    onSnapshot = { snap -> applySnapshot(snap) },
                    onDeviceToolRequest = { req ->
                        viewModelScope.launch {
                            val result = deviceHub.execute(req)
                            runCatching { api.submitDeviceToolResult(baseUrl, token, result) }
                        }
                    },
                    onError = { err ->
                        if (err is DotApiException.Unauthorized) {
                            hadAuthError = true
                            showStatusHint("电脑配对凭证已变更，请重新配对")
                        }
                    }
                )
                if (hadAuthError || _uiState.value.savedConnection?.token != token) break
                delay(5000)
            }
        }
    }

    fun syncDeviceCapabilitiesToBridge(baseUrl: String? = null, token: String? = null) {
        val targetBase = baseUrl ?: _uiState.value.activeBaseUrl ?: return
        val targetToken = token ?: _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching {
                api.registerDeviceCapabilities(
                    baseUrl = targetBase,
                    token = targetToken,
                    clientId = deviceClientId,
                    deviceName = android.os.Build.MODEL ?: "Android",
                    appVersion = ai.finvo.dot.mobile.BuildConfig.VERSION_NAME,
                    osVersion = android.os.Build.VERSION.RELEASE ?: "",
                    modules = deviceHub.buildCapabilityDescriptors()
                )
            }
        }
    }

    private suspend fun registerAndroidDeviceIfPaired() {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        val deviceToken = storage.getOrCreateDevicePushToken()
        val deviceModel = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .joinToString(" ").trim().ifBlank { "Android" }
        runCatching {
            api.registerPushDevice(base, token, deviceToken, deviceModel)
        }
    }

    private suspend fun syncAuthorizedCalendarSilentlyIfConnected() {
        if (!storage.hasEnabledCalendarSync || !calendarManager.hasReadPermission()) return
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        val events = calendarManager.fetchSevenDayEvents()
        val res = runCatching {
            api.syncDeviceContext(base, token, events = events, calendarAuthorized = true)
        }.getOrNull()
        res?.snapshot?.let { applySnapshot(it) }
    }

    fun authorizeAndSyncCalendar() {
        storage.hasEnabledCalendarSync = true
        refreshPhonePermissions()
        viewModelScope.launch {
            if (!calendarManager.hasReadPermission()) {
                showStatusHint("请先在系统弹窗中允许读取日历")
                return@launch
            }
            val events = calendarManager.fetchSevenDayEvents()
            val base = _uiState.value.activeBaseUrl
            val token = _uiState.value.savedConnection?.token
            if (base != null && token != null) {
                try {
                    val res = api.syncDeviceContext(base, token, events = events, calendarAuthorized = true)
                    res.snapshot?.let { applySnapshot(it) }
                    showStatusHint("已同步近 7 天共 ${events.size} 条系统日程")
                } catch (e: Exception) {
                    showStatusHint(e.message ?: "日历同步失败")
                }
            } else {
                showStatusHint("已读取本机 ${events.size} 条日程，联上电脑后自动同步")
            }
        }
    }

    fun clearSyncedCalendar() {
        storage.hasEnabledCalendarSync = false
        viewModelScope.launch {
            val base = _uiState.value.activeBaseUrl
            val token = _uiState.value.savedConnection?.token
            if (base != null && token != null) {
                runCatching {
                    api.syncDeviceContext(base, token, clear = true)
                }.getOrNull()?.snapshot?.let { applySnapshot(it) }
            }
            showStatusHint("已清空已同步的手机日历副本")
        }
    }

    fun setLiveGuardEnabled(enabled: Boolean) {
        storage.liveGuardEnabled = enabled
        DotLiveGuardService.syncState(appContext, enabled && _uiState.value.savedConnection != null)
        refreshPhonePermissions()
        showStatusHint(if (enabled) "已开启低功耗后台轻守护" else "已关闭后台轻守护，改用定时巡检")
    }

    fun setAppearance(pref: DotAppearancePreference) {
        storage.appearanceRaw = pref.raw
        _uiState.update { it.copy(appearance = pref) }
    }

    fun setSelectedTab(tab: DotMainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun setOnboardingStep(step: Int) {
        _uiState.update { it.copy(onboardingStep = step.coerceIn(1, 3)) }
    }

    fun finishOnboarding() {
        storage.hasCompletedOnboarding = true
        _uiState.update { it.copy(hasCompletedOnboarding = true) }
    }

    fun replayOnboarding() {
        storage.hasCompletedOnboarding = false
        _uiState.update { it.copy(hasCompletedOnboarding = false, onboardingStep = 1) }
    }

    fun enterSoloMode() {
        storage.hasCompletedOnboarding = true
        _uiState.update {
            it.copy(
                hasCompletedOnboarding = true,
                routeKind = DotRouteKind.SOLO,
                selectedTab = DotMainTab.TODAY
            )
        }
    }

    fun disconnectComputer() {
        sseJob?.cancel()
        standbyWatchdogJob?.cancel()
        nsdDiscovery.stopSearching()
        storage.clearAllHosts()
        DotProactiveWorker.cancel(appContext)
        DotLiveGuardService.syncState(appContext, false)
        val solo = DotDashboardSnapshot.soloDefault()
        storage.saveSnapshot(solo)
        _uiState.update {
            it.copy(
                savedConnection = null,
                savedConnections = emptyList(),
                activeHostId = null,
                hostStatuses = emptyMap(),
                standbyApprovalAlert = null,
                activeBaseUrl = null,
                routeKind = DotRouteKind.SOLO,
                snapshot = solo,
                connectorLedger = null,
                sessionDetails = emptyMap(),
                sessionStreams = emptyMap()
            )
        }
        DotTodayAppWidgetProvider.updateAllWidgets(appContext)
        showStatusHint("已断开全部电脑连接")
    }

    suspend fun pairWithComputer(pin: String, explicitUrls: List<String> = emptyList()): Boolean {
        _uiState.update { it.copy(isBusy = true, statusHint = null, pinPromptFeedback = null) }
        return try {
            val nsdUrls = _uiState.value.discoveredComputers.map { it.baseUrl }
            val candidates = (explicitUrls + nsdUrls).distinct()
            val deviceName = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
                .joinToString(" ").trim().ifBlank { "Android" }
            val result = api.pair(pin = pin, candidateUrls = candidates, deviceName = deviceName)
            upsertSavedConnection(result.connection, makeActive = true)
            _uiState.update {
                it.copy(
                    activeBaseUrl = result.baseUrl,
                    routeKind = result.route
                )
            }
            applySnapshot(result.snapshot)
            DotProactiveWorker.schedule(appContext)
            if (storage.liveGuardEnabled) DotLiveGuardService.syncState(appContext, true)
            startLiveEventStream(result.baseUrl, result.connection.token)
            startStandbyHostWatchdogs()
            viewModelScope.launch {
                refreshConnectors()
                syncAuthorizedCalendarSilentlyIfConnected()
                registerAndroidDeviceIfPaired()
            }
            showStatusHint("已连上「${result.connection.deviceName}」")
            true
        } catch (e: Exception) {
            showStatusHint(e.message ?: "配对未成功，请检查地址与 6 位码")
            false
        } finally {
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun triggerPinPromptOnMac(baseUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(pinPromptFeedback = "正在向电脑发送提醒…") }
            val msg = runCatching { api.requestPinOnMac(baseUrl) }
                .getOrElse { it.message ?: "未能唤醒电脑配对弹窗" }
            _uiState.update { it.copy(pinPromptFeedback = msg) }
        }
    }

    fun openChatDrawer(focusKeyboard: Boolean = true, startDictation: Boolean = false) {
        _uiState.update {
            it.copy(
                showChatDrawer = true,
                chatAutoFocus = focusKeyboard,
                chatAutoStartDictation = startDictation
            )
        }
        syncPresenceHeartbeat()
    }

    fun closeChatDrawer() {
        _uiState.update {
            it.copy(
                showChatDrawer = false,
                chatEntry = null,
                activeReplyToMessageId = null,
                chatAutoFocus = false,
                chatAutoStartDictation = false
            )
        }
        syncPresenceHeartbeat()
    }

    fun openLightweightAction(prompt: String, scheduleItemId: String? = null) {
        _uiState.update {
            it.copy(
                chatEntry = DotChatEntry(
                    source = if (scheduleItemId == null) "timeline_action" else "schedule_proactive",
                    prefill = prompt,
                    scheduleItemId = scheduleItemId
                )
            )
        }
        openChatDrawer(focusKeyboard = true)
    }

    fun openProactiveOutreach(messageId: String, focusKeyboard: Boolean = false) {
        val msg = _uiState.value.snapshot.messages.firstOrNull { it.id == messageId }
        _uiState.update {
            it.copy(
                activeReplyToMessageId = messageId,
                chatEntry = DotChatEntry(
                    source = "proactive_reply",
                    prefill = "",
                    replies = msg?.quickReplies.orEmpty(),
                    targetMessageId = messageId
                )
            )
        }
        openChatDrawer(focusKeyboard = focusKeyboard)
    }

    fun openNavigationDossier(dossier: DotDossier?) {
        _uiState.update { it.copy(navigationDossier = dossier) }
    }

    fun openReaderDossier(dossier: DotDossier?) {
        _uiState.update { it.copy(readerDossier = dossier) }
    }

    fun clearChatEntry() {
        _uiState.update { it.copy(chatEntry = null) }
    }

    fun handleIncomingUri(uri: Uri) {
        if (uri.scheme?.lowercase() != "dotmobile") return
        when (uri.host?.lowercase()) {
            "today" -> _uiState.update { it.copy(selectedTab = DotMainTab.TODAY) }
            "dossiers" -> _uiState.update { it.copy(selectedTab = DotMainTab.DOSSIERS) }
            "memory" -> _uiState.update { it.copy(selectedTab = DotMainTab.MEMORY) }
            "connect" -> _uiState.update { it.copy(selectedTab = DotMainTab.CONNECT) }
            "quick-capture" -> {
                _uiState.update { it.copy(selectedTab = DotMainTab.TODAY) }
                refreshLocalCapabilitiesState()
                val pendingShare = storage.consumePendingShareCapture()
                if (pendingShare != null && (pendingShare.text.isNotBlank() || pendingShare.attachments.isNotEmpty())) {
                    openChatDrawer(focusKeyboard = false)
                    submitCommand(
                        rawText = pendingShare.text,
                        source = pendingShare.source,
                        bypassConsentCheck = true,
                        attachments = pendingShare.attachments
                    )
                } else {
                    openChatDrawer(focusKeyboard = true)
                }
            }
            "chat" -> {
                val msgId = uri.getQueryParameter("messageId")?.takeIf { it.isNotBlank() }
                if (msgId != null) {
                    openProactiveOutreach(msgId, focusKeyboard = false)
                } else {
                    openChatDrawer(focusKeyboard = false)
                }
            }
            "pair" -> {
                val parsed = DotPairingParser.parse(uri.toString())
                if (parsed?.pin != null) {
                    val urls = listOfNotNull(parsed.lanUrl, parsed.remoteUrl)
                    viewModelScope.launch {
                        if (pairWithComputer(parsed.pin, urls)) {
                            finishOnboarding()
                        }
                    }
                }
            }
        }
    }

    fun unreadProactiveMessages(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotChatMessage> =
        snap.messages.filter { it.role == "assistant" && it.proactive == true && it.unread == true }

    fun unreadCardProactiveMessages(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotChatMessage> =
        unreadProactiveMessages(snap).filter { it.proactiveSurface != "whisper" }

    fun unreadWhisperProactiveMessages(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotChatMessage> =
        unreadProactiveMessages(snap).filter { it.proactiveSurface == "whisper" }

    fun effectiveMainLiveStream(state: DotUiState = _uiState.value): DotLiveStreamState? {
        state.liveStreamState?.let { return it }
        val run = state.snapshot.activeChatRun ?: return null
        return DotLiveStreamState(
            requestId = run.requestId,
            toolSteps = run.toolSteps,
            text = run.textPreview.orEmpty(),
            widgets = emptyList()
        )
    }

    fun effectiveMainStatusLabel(state: DotUiState = _uiState.value): String {
        val live = effectiveMainLiveStream(state)
        val running = live?.toolSteps?.lastOrNull { it.status == "run" }
        if (running != null) {
            val label = running.label.trim()
            val detail = running.detail?.trim().orEmpty()
            if (label.isNotEmpty() && detail.isNotEmpty()) return "$label：$detail"
            if (label.isNotEmpty()) return "$label…"
        }
        val runLabel = state.snapshot.activeChatRun?.label?.trim().orEmpty()
        if (runLabel.isNotEmpty()) return runLabel
        val activity = state.snapshot.advisorActivity
        if (activity != null && activity.kind == "chat") {
            val trimmed = activity.label.trim()
            if (trimmed.isNotEmpty()) return trimmed
        }
        return "参谋正在理解并安排办理…"
    }

    fun activeAdvisorStatusText(state: DotUiState = _uiState.value): String? {
        val live = effectiveMainLiveStream(state)
        if (live != null) {
            val running = live.toolSteps.lastOrNull { it.status == "run" }
            if (running != null) {
                val label = running.label.trim()
                val detail = running.detail?.trim().orEmpty()
                if (label.isNotEmpty() && detail.isNotEmpty()) return "$label：$detail"
                if (label.isNotEmpty()) return "$label…"
            }
            val runLabel = state.snapshot.activeChatRun?.label?.trim().orEmpty()
            if (runLabel.isNotEmpty()) return runLabel
            return "参谋正在理解并安排办理…"
        }
        if (state.isSendingCommand) {
            return "参谋正在理解并安排办理…"
        }
        val activityLabel = state.snapshot.advisorActivity?.label?.trim().orEmpty()
        if (activityLabel.isNotEmpty()) {
            return activityLabel
        }
        return null
    }

    fun setDossiersScope(scope: String) {
        val normalized = when (scope) {
            "all" -> "all"
            "outputs" -> "outputs"
            else -> "curated"
        }
        _uiState.update { it.copy(dossiersScope = normalized) }
        if (normalized == "all" && _uiState.value.allSessions.isEmpty()) {
            refreshAllSessions(silent = false)
        } else if (normalized == "outputs" && _uiState.value.outputArchive.isEmpty()) {
            loadOutputArchive(silent = false)
        }
    }

    fun acceptOnboardingProposal(proposal: DotOnboardingProposal) {
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        if (base.isNullOrBlank() || token.isNullOrBlank()) {
            showStatusHint("连上电脑后即可一键交给 Dot 办妥")
            return
        }
        if (proposal.id in _uiState.value.acceptingProposalIds) return
        _uiState.update { it.copy(acceptingProposalIds = it.acceptingProposalIds + proposal.id) }
        viewModelScope.launch {
            try {
                val res = api.acceptOnboardingProposal(base, token, proposal.id, proposal)
                res.snapshot?.let { applySnapshot(it) }
                if (res.ok) {
                    _uiState.update {
                        it.copy(acceptedProposalIds = it.acceptedProposalIds + proposal.id)
                    }
                    showStatusHint(if (proposal.actionKind == "session") "已发起只读梳理会话" else "已建立守候例行")
                } else {
                    showStatusHint(res.error ?: "暂时未能安排，请稍后再试")
                }
            } catch (_: Exception) {
                showStatusHint("暂时未能安排，请稍后再试")
            } finally {
                _uiState.update { it.copy(acceptingProposalIds = it.acceptingProposalIds - proposal.id) }
            }
        }
    }

    fun loadOutputArchive(silent: Boolean = false, kind: String? = null, workspace: String? = null, query: String = "") {
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        if (base.isNullOrBlank() || token.isNullOrBlank()) {
            val cached = _uiState.value.snapshot.recentOutputs
            if (_uiState.value.outputArchive.isEmpty() && cached.isNotEmpty()) {
                _uiState.update { it.copy(outputArchive = cached) }
            }
            return
        }
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(isLoadingOutputArchive = true) }
            try {
                val res = api.fetchOutputArchive(base, token, kind = kind, workspace = workspace, query = query, limit = 50)
                if (res.ok) {
                    _uiState.update { it.copy(outputArchive = res.items) }
                }
            } catch (_: Exception) {
                val cached = _uiState.value.snapshot.recentOutputs
                if (_uiState.value.outputArchive.isEmpty() && cached.isNotEmpty()) {
                    _uiState.update { it.copy(outputArchive = cached) }
                }
            } finally {
                _uiState.update { it.copy(isLoadingOutputArchive = false) }
            }
        }
    }

    fun openOutputItem(item: DotOutputItem) {
        _uiState.update { it.copy(readerOutputItem = item) }
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        _uiState.update { it.copy(isLoadingOutputDetail = true) }
        viewModelScope.launch {
            try {
                val res = api.fetchOutputDetail(base, token, item.id)
                if (res.ok && res.item != null && _uiState.value.readerOutputItem?.id == item.id) {
                    _uiState.update { it.copy(readerOutputItem = res.item) }
                }
            } catch (_: Exception) {
                // Keep preview metadata
            } finally {
                _uiState.update { it.copy(isLoadingOutputDetail = false) }
            }
        }
    }

    fun openWorkstreamWiki(wikiKey: String, fallbackTitle: String) {
        val outputId = "out-wiki-${wikiKey.replace("/", "-")}"
        val existing = _uiState.value.outputArchive.firstOrNull { it.id == outputId }
            ?: _uiState.value.snapshot.recentOutputs.firstOrNull { it.id == outputId }
        if (existing != null) {
            openOutputItem(existing)
        } else {
            openOutputItem(
                DotOutputItem(
                    id = outputId,
                    kind = "wiki",
                    title = fallbackTitle,
                    workspaceTitle = fallbackTitle,
                    sourceId = wikiKey
                )
            )
        }
    }

    fun closeOutputReader() {
        _uiState.update { it.copy(readerOutputItem = null, isLoadingOutputDetail = false) }
    }

    fun continueChatWithOutput(item: DotOutputItem) {
        _uiState.update {
            it.copy(
                readerOutputItem = null,
                chatEntry = DotChatEntry(
                    source = "output_archive",
                    prefill = "接着「${item.title}」这份${item.kindLabel}继续推进："
                )
            )
        }
        openChatDrawer(focusKeyboard = true)
    }

    // MARK: - Stage 17 宣纸微卡片

    fun openMicroCard(card: DotMicroCard) {
        val current = _uiState.value.snapshot.microCards.firstOrNull { it.id == card.id } ?: card
        _uiState.update { it.copy(selectedMicroCard = current) }
    }

    fun openMicroCardFromDossier(dossier: DotDossier) {
        dossier.microCard?.let { openMicroCard(it) }
    }

    fun closeMicroCard() {
        _uiState.update { it.copy(selectedMicroCard = null) }
    }

    private fun applyMicroCardMutationResponse(res: DotMicroCardMutationResponse) {
        res.snapshot?.let {
            applySnapshot(it)
        } ?: _uiState.update { s ->
            val nextCards = when {
                res.cards != null -> res.cards
                res.card != null -> {
                    val idx = s.snapshot.microCards.indexOfFirst { it.id == res.card.id }
                    if (idx >= 0) {
                        s.snapshot.microCards.toMutableList().apply { set(idx, res.card) }
                    } else {
                        listOf(res.card) + s.snapshot.microCards
                    }
                }
                else -> s.snapshot.microCards
            }
            val syncedSelected = when {
                res.card != null && s.selectedMicroCard?.id == res.card.id -> res.card
                s.selectedMicroCard != null -> nextCards.firstOrNull { it.id == s.selectedMicroCard.id }
                else -> null
            }
            s.copy(
                snapshot = s.snapshot.copy(microCards = nextCards),
                selectedMicroCard = syncedSelected
            )
        }
    }

    fun refreshMicroCard(card: DotMicroCard, live: Boolean = true) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("先连回电脑工作台，再刷新微卡片数据。")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        if (card.id in _uiState.value.refreshingMicroCardIds) return
        _uiState.update { it.copy(refreshingMicroCardIds = it.refreshingMicroCardIds + card.id) }
        viewModelScope.launch {
            try {
                val res = api.refreshMicroCard(base, token, card.id, live = live)
                applyMicroCardMutationResponse(res)
                showStatusHint("「${card.title}」已更新")
            } catch (e: Exception) {
                showStatusHint("刷新未完成：${e.message ?: "请稍后重试"}")
            } finally {
                _uiState.update { it.copy(refreshingMicroCardIds = it.refreshingMicroCardIds - card.id) }
            }
        }
    }

    fun toggleMicroCardPin(card: DotMicroCard) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("先连回电脑工作台，再调整首页置顶。")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        val targetPinned = !card.pinnedToToday
        viewModelScope.launch {
            try {
                val res = api.setMicroCardPinned(base, token, card.id, pinned = targetPinned)
                applyMicroCardMutationResponse(res)
                showStatusHint(if (targetPinned) "已钉到今日焦点" else "已从今日焦点移至档案库")
            } catch (e: Exception) {
                showStatusHint(e.message ?: "操作未完成")
            }
        }
    }

    fun approveMicroCard(card: DotMicroCard, pinnedToToday: Boolean = true) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("先连回电脑工作台，再启用微卡片。")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.approveMicroCard(base, token, card.id, pinnedToToday = pinnedToToday)
                applyMicroCardMutationResponse(res)
                showStatusHint("「${card.title}」已启用")
            } catch (e: Exception) {
                showStatusHint(e.message ?: "启用未完成")
            }
        }
    }

    fun deleteMicroCard(card: DotMicroCard) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("先连回电脑工作台，再移除微卡片。")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.deleteMicroCard(base, token, card.id)
                if (res.snapshot != null) {
                    applySnapshot(res.snapshot)
                    _uiState.update { s ->
                        if (s.selectedMicroCard?.id == card.id) s.copy(selectedMicroCard = null) else s
                    }
                } else {
                    _uiState.update { s ->
                        val nextCards = res.cards ?: s.snapshot.microCards.filterNot { it.id == card.id }
                        s.copy(
                            snapshot = s.snapshot.copy(microCards = nextCards),
                            selectedMicroCard = if (s.selectedMicroCard?.id == card.id) null else s.selectedMicroCard
                        )
                    }
                }
                showStatusHint("已移除「${card.title}」")
            } catch (e: Exception) {
                showStatusHint(e.message ?: "移除未完成")
            }
        }
    }

    fun shareMicroCardToWeChat(card: DotMicroCard) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("先连回电脑工作台，再生成微信分享确认。")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.stageMicroCardWeChatShare(base, token, card.id)
                applyMicroCardMutationResponse(res)
                _uiState.update {
                    it.copy(
                        selectedMicroCard = null,
                        chatEntry = DotChatEntry(source = "micro_card_share", prefill = "")
                    )
                }
                openChatDrawer(focusKeyboard = false)
                res.widget?.let { w ->
                    showStatusHint("已转交参谋安全核验（${w.primaryLabel ?: w.title ?: "发到微信"}）")
                }
            } catch (e: Exception) {
                showStatusHint(e.message ?: "生成微信分享未完成")
            }
        }
    }

    fun editMicroCardInChat(card: DotMicroCard) {
        _uiState.update {
            it.copy(
                selectedMicroCard = null,
                chatEntry = DotChatEntry(
                    source = "micro_card_edit",
                    prefill = "修改我的个人微卡片「${card.title}」：我希望"
                )
            )
        }
        openChatDrawer(focusKeyboard = true)
    }

    fun refreshAllSessions(silent: Boolean = false) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isLoadingAllSessions = true) }
            }
            try {
                val res = api.fetchAllSessions(base, token)
                if (res.ok) {
                    _uiState.update {
                        it.copy(
                            allSessions = res.sessions,
                            allSessionsTotalCount = res.totalCount ?: res.sessions.size
                        )
                    }
                }
            } catch (_: Exception) {
                if (!silent) {
                    showStatusHint("暂时无法拉取全量会话历史")
                }
            } finally {
                _uiState.update { it.copy(isLoadingAllSessions = false) }
            }
        }
    }

    fun activeDossiers(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotDossier> =
        orderedDossiers(snap.dossiers.filter { !it.isArchivedSession })

    fun archivedDossiers(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotDossier> =
        snap.dossiers.filter { it.isArchivedSession }.sortedByDescending { it.updatedAt.orEmpty() }

    fun activeCarouselCards(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotDossier> {
        val seen = HashSet<String>()
        val current = snap.dossiers.associateBy { it.id }
        val baseCards = (snap.carouselCards.map { card ->
            val d = current[card.id]
            if (d != null) {
                card.copy(
                    origin = d.origin ?: card.origin,
                    prebakeTrigger = d.prebakeTrigger ?: card.prebakeTrigger,
                    archived = d.isArchivedSession
                )
            } else card
        } + snap.dossiers).filter { !it.isArchivedSession && seen.add(it.id) }

        val outreachCards = unreadCardProactiveMessages(snap).takeLast(2).reversed().map { msg ->
            val title = msg.proactiveTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "参谋新报"
            val preview = DotChatMarkdownParser.proactiveCardPreview(msg.text, maxLines = 4)
            DotDossier(
                id = "${DotDossier.PROACTIVE_OUTREACH_PREFIX}${msg.id}",
                title = title,
                whyHere = proactiveShortTime(msg.createdAt),
                workspaceTitle = "参谋新报",
                status = "wait",
                statusLabel = "参谋新报",
                summary = preview,
                source = msg.id,
                updatedAt = msg.createdAt,
                artifactKind = "none",
                origin = "proactive_outreach"
            )
        }
        val microDossiers = snap.microCards
            .filter { it.isActive && it.pinnedToToday }
            .take(2)
            .map { card ->
                DotDossier(
                    id = "${DotDossier.MICRO_CARD_PREFIX}${card.id}",
                    title = card.title,
                    whyHere = card.updatedLabel,
                    workspaceTitle = card.cadenceLabel,
                    status = "quiet",
                    statusLabel = "微卡片",
                    summary = card.sourceSummary,
                    updatedAt = card.updatedAt,
                    artifactKind = "none",
                    microCard = card
                )
            }
        return (outreachCards + microDossiers + orderedDossiers(baseCards)).take(5)
    }

    private fun orderedDossiers(items: List<DotDossier>): List<DotDossier> =
        DotDossier.orderedForDisplay(items)

    fun memoryItems(snap: DotDashboardSnapshot = _uiState.value.snapshot): List<DotMemoryItem> {
        val canonical = snap.memoryItems
        val known = canonical.map { it.id }.toSet()
        val hasRemote = canonical.any { !it.id.startsWith("local-") }
        val traits = (if (hasRemote) emptyList() else snap.traits.filter { it.id !in known }).map { t ->
            DotMemoryItem(
                id = t.id,
                text = t.label,
                active = t.active,
                category = t.category,
                sourceKind = "manual",
                provenance = t.source ?: "来自长期偏好",
                effect = t.whenToUse.orEmpty(),
                updatedAt = t.updatedAt
            )
        }
        val notes = snap.notes.filter { it.id !in known && (!hasRemote || it.id.startsWith("local-")) }.map { n ->
            DotMemoryItem(
                id = n.id,
                text = n.text,
                active = true,
                category = "note",
                sourceKind = "manual",
                provenance = n.source,
                effect = n.whenToUse.orEmpty(),
                updatedAt = n.createdAt,
                relativeTime = n.relativeTime
            )
        }
        return canonical + traits + notes
    }

    fun connectors(): List<DotConnectorItem> {
        val state = _uiState.value
        val snap = state.snapshot
        val bridgeItems = snap.connectors.ifEmpty { state.connectorLedger?.connectors.orEmpty() }
        val connected = state.activeBaseUrl != null && state.savedConnection != null
        val defaults = listOf(
            Triple("mac_bridge", "mac_base", "电脑守护桥"),
            Triple("workspace_grants", "mac_base", "电脑工作区目录读取范围"),
            Triple("google_suite", "external_apps", "Google 三件套（Gmail · 日历 · Drive）"),
            Triple("flomo", "external_apps", "flomo 浮墨笔记"),
            Triple("dida", "external_apps", "滴答清单"),
            Triple("wechat", "external_apps", "微信通知通道")
        )
        return defaults.map { (id, group, title) ->
            val existing = bridgeItems.firstOrNull { it.id == id } ?: DotConnectorItem(
                id = id, group = group, title = title, subtitle = "",
                boundaryNote = "", connected = false, enabled = false, statusText = "未连接", canToggle = false
            )
            if (id == "mac_bridge") {
                existing.copy(
                    title = if (!connected) title else "${snap.deviceName} · 守护桥",
                    subtitle = "Wi-Fi / 5G 可切换 · 共用工作会话",
                    connected = connected,
                    enabled = connected,
                    statusText = if (state.isReconnecting) "正在连接" else if (connected) "已连" else "未连接",
                    canToggle = false
                )
            } else {
                existing
            }
        }
    }

    fun markAllProactiveRead() {
        val state = _uiState.value
        val lastUnread = unreadProactiveMessages(state.snapshot).lastOrNull() ?: return
        val updatedMsgs = state.snapshot.messages.map { m ->
            if (m.unread == true) m.copy(unread = false) else m
        }
        val updatedInsight = if (state.snapshot.liveInsight?.unread == true) {
            state.snapshot.liveInsight.copy(unread = false)
        } else {
            state.snapshot.liveInsight
        }
        applySnapshot(
            state.snapshot.copy(
                messages = updatedMsgs,
                unreadProactiveCount = 0,
                liveInsight = updatedInsight
            )
        )
        val base = state.activeBaseUrl ?: return
        val token = state.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching { api.markMessagesRead(base, token, upToMessageId = lastUnread.id) }
        }
    }

    fun markProactiveMessageRead(messageId: String) {
        val state = _uiState.value
        val updatedMsgs = state.snapshot.messages.map { m ->
            if (m.id == messageId && m.unread == true) m.copy(unread = false) else m
        }
        val unreadCount = updatedMsgs.count { it.role == "assistant" && it.proactive == true && it.unread == true }
        val updatedInsight = if (unreadCount == 0 && state.snapshot.liveInsight?.unread == true &&
            (state.snapshot.liveInsight.id.startsWith("ins-") ||
                state.snapshot.liveInsight.sourceRef == "chief" ||
                state.snapshot.liveInsight.sourceRef == "chief_whisper")
        ) {
            state.snapshot.liveInsight.copy(unread = false)
        } else {
            state.snapshot.liveInsight
        }
        val newSnap = state.snapshot.copy(
            messages = updatedMsgs,
            unreadProactiveCount = unreadCount,
            liveInsight = updatedInsight
        )
        applySnapshot(newSnap)

        val base = state.activeBaseUrl ?: return
        val token = state.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching { api.markMessagesRead(base, token, messageId = messageId) }
        }
    }

    fun dismissLiveInsight() {
        val insight = _uiState.value.snapshot.liveInsight ?: return
        if (!insight.unread) return
        actOnLiveInsight(insight, "dismiss")
    }

    fun openLiveInsightInChat() {
        val unread = unreadProactiveMessages()
        if (unread.isNotEmpty()) {
            openProactiveOutreach(unread.last().id, focusKeyboard = false)
            return
        }
        val insight = _uiState.value.snapshot.liveInsight ?: return
        if (!insight.unread) return
        val replies = insight.suggestedReplies.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val detail = insight.prompt ?: insight.eyebrow
        _uiState.update {
            it.copy(
                chatEntry = DotChatEntry(
                    source = "live_insight",
                    prefill = replies.firstOrNull() ?: if (detail.isEmpty()) "" else "请帮我跟进这条提醒：$detail",
                    title = insight.title.ifEmpty { "参谋轻提醒" },
                    detail = detail,
                    replies = replies
                )
            )
        }
        openChatDrawer(focusKeyboard = true)
        actOnLiveInsight(insight, "mark_read")
    }

    private fun actOnLiveInsight(insight: DotLiveInsight, action: String) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("连上电脑后可同步这条提醒")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.actOnLiveInsight(base, token, action, insight.id)
                accept(res)
                if (res.snapshot == null && _uiState.value.snapshot.liveInsight?.id == insight.id) {
                    val nextInsight = if (action == "dismiss") null else insight.copy(unread = false)
                    applySnapshot(_uiState.value.snapshot.copy(liveInsight = nextInsight))
                }
            } catch (e: Exception) {
                showStatusHint(e.message ?: "处理轻提醒失败")
            }
        }
    }

    fun confirmAIConsentAndSend() {
        val pending = _uiState.value.pendingConsentCommand ?: return
        storage.hasGrantedAIConsent = true
        _uiState.update { it.copy(hasGrantedAIConsent = true, pendingConsentCommand = null) }
        viewModelScope.launch {
            if (pending.sessionId != null) {
                streamInSession(pending.sessionId, pending.text, pending.attachments)
            } else {
                submitCommand(
                    rawText = pending.text,
                    source = pending.source,
                    confirmTierC = pending.confirmTierC,
                    bypassConsentCheck = true,
                    scheduleItemId = pending.scheduleItemId,
                    operationId = pending.id,
                    attachments = pending.attachments,
                    replyToMessageId = pending.replyToMessageId
                )
            }
        }
    }

    fun savePendingCommandLocallyWithoutSending() {
        val pending = _uiState.value.pendingConsentCommand ?: return
        _uiState.update { it.copy(pendingConsentCommand = null) }
        val nowIso = Instant.now().toString()
        val noteId = "local-consent-skip-${UUID.randomUUID().toString().take(8)}"
        val cleanText = pending.text.trim().ifEmpty { "已选图片（仅存本机）" }
        val note = DotMemoryNote(id = noteId, text = cleanText, source = "仅存本机", createdAt = nowIso)
        val snap = _uiState.value.snapshot
        val newSnap = snap.copy(
            notes = listOf(note) + snap.notes,
            messages = if (pending.sessionId != null) {
                snap.messages
            } else {
                snap.messages + listOf(
                    DotChatMessage(role = "user", text = cleanText, createdAt = nowIso),
                    DotChatMessage(
                        role = "assistant",
                        text = "已遵照你的选择，仅存在手机本机「记忆」页，不会发送到电脑或外部服务。",
                        tier = "tier_a",
                        createdAt = nowIso
                    )
                )
            }
        )
        applySnapshot(newSnap)
        presentUndoBanner("已仅存本机记忆", localUndoAction = {
            applySnapshot(_uiState.value.snapshot.copy(notes = _uiState.value.snapshot.notes.filterNot { it.id == noteId }))
        })
    }

    fun dismissTierCProposal() {
        _uiState.update { it.copy(activeTierCProposal = null) }
    }

    fun submitCommand(
        rawText: String,
        source: String = "capsule",
        confirmTierC: String? = null,
        bypassConsentCheck: Boolean = false,
        scheduleItemId: String? = null,
        operationId: String = UUID.randomUUID().toString(),
        attachments: List<DotOutgoingAttachment> = emptyList(),
        replyToMessageId: String? = null
    ) {
        viewModelScope.launch {
            submitCommandSuspend(
                rawText = rawText,
                source = source,
                confirmTierC = confirmTierC,
                bypassConsentCheck = bypassConsentCheck,
                scheduleItemId = scheduleItemId,
                operationId = operationId,
                attachments = attachments,
                replyToMessageId = replyToMessageId
            )
        }
    }

    suspend fun submitCommandSuspend(
        rawText: String,
        source: String = "capsule",
        confirmTierC: String? = null,
        bypassConsentCheck: Boolean = false,
        scheduleItemId: String? = null,
        operationId: String = UUID.randomUUID().toString(),
        attachments: List<DotOutgoingAttachment> = emptyList(),
        replyToMessageId: String? = null
    ) {
        val trimmed = rawText.trim()
        val state = _uiState.value
        if ((trimmed.isEmpty() && attachments.isEmpty()) || state.isSendingCommand) return

        val resolvedReplyId = replyToMessageId ?: state.activeReplyToMessageId
        if (confirmTierC == null) {
            _uiState.update { it.copy(activeReplyToMessageId = null) }
        }

        val willRouteStandalone = state.activeBaseUrl == null &&
            confirmTierC == null &&
            state.standaloneConfig.isConfigured &&
            (state.savedConnection == null || state.standaloneConfig.useWhenMacOffline)
        if (state.savedConnection != null && confirmTierC == null && !bypassConsentCheck && !state.hasGrantedAIConsent && !willRouteStandalone) {
            _uiState.update {
                it.copy(
                    pendingConsentCommand = DotPendingConsentCommand(
                        id = operationId,
                        text = trimmed,
                        source = source,
                        confirmTierC = confirmTierC,
                        scheduleItemId = scheduleItemId,
                        attachments = attachments,
                        replyToMessageId = resolvedReplyId
                    )
                )
            }
            return
        }

        if (resolvedReplyId != null &&
            state.snapshot.messages.any { it.id == resolvedReplyId && it.proactive == true && it.unread == true }
        ) {
            markProactiveMessageRead(resolvedReplyId)
        }

        val nowIso = Instant.now().toString()
        val optimisticAttachments = if (attachments.isEmpty()) null else makeOptimisticAttachments(attachments, operationId)
        _uiState.update { s ->
            val nextMsgs = if (confirmTierC == null) {
                s.snapshot.messages + DotChatMessage(
                    id = "optimistic-$operationId",
                    role = "user",
                    text = trimmed,
                    createdAt = nowIso,
                    attachments = optimisticAttachments
                )
            } else {
                s.snapshot.messages
            }
            s.copy(isSendingCommand = true, snapshot = s.snapshot.copy(messages = nextMsgs))
        }

        try {
            val stateBeforeSend = _uiState.value
            val forcePhoneStandalone = confirmTierC == null && stateBeforeSend.standaloneConfig.isReady && stateBeforeSend.standaloneConfig.preferStandaloneMode
            val base = stateBeforeSend.activeBaseUrl
            val token = stateBeforeSend.savedConnection?.token
            if (!forcePhoneStandalone && base != null && token != null) {
                try {
                    val outgoing = attachments.ifEmpty { null }
                    val res = if (confirmTierC != null) {
                        api.sendCommand(
                            baseUrl = base, token = token, text = trimmed, source = source,
                            clientRequestId = operationId, operationId = operationId,
                            confirmTierC = confirmTierC, scheduleItemId = scheduleItemId,
                            attachments = outgoing, replyToMessageId = resolvedReplyId
                        )
                    } else {
                        _uiState.update { it.copy(liveStreamState = DotLiveStreamState(requestId = operationId)) }
                        api.streamCommand(
                            baseUrl = base, token = token, text = trimmed, source = source,
                            clientRequestId = operationId, operationId = operationId,
                            scheduleItemId = scheduleItemId, attachments = outgoing,
                            replyToMessageId = resolvedReplyId
                        ) { chunk ->
                            applyMainChunk(chunk, operationId)
                        }
                    }
                    _uiState.update { it.copy(liveStreamState = null) }
                    if (_uiState.value.savedConnection?.token != token) return
                    postInterruptPollJob?.cancel()
                    res.snapshot?.let { applySnapshot(it) }
                    if (!res.ok) {
                        _uiState.update { s ->
                            s.copy(snapshot = s.snapshot.copy(messages = s.snapshot.messages.filterNot { it.id == "optimistic-$operationId" }))
                        }
                        showStatusHint(res.error ?: res.reply ?: "电脑暂时无法完成这项操作")
                        return
                    }
                    if (res.tierCProposal != null) {
                        _uiState.update { it.copy(activeTierCProposal = res.tierCProposal) }
                    } else if (res.tier == "tier_a" && res.undoToken != null) {
                        presentUndoBanner("已记入记忆，点此可撤回", undoToken = res.undoToken)
                    }
                    return
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    _uiState.update { it.copy(liveStreamState = null) }
                    if (e is DotApiException.Unauthorized) {
                        _uiState.update { s ->
                            s.copy(
                                routeKind = DotRouteKind.OFFLINE_QUEUE,
                                snapshot = s.snapshot.copy(messages = s.snapshot.messages.filterNot { it.id == "optimistic-$operationId" })
                            )
                        }
                        showStatusHint("电脑配对凭证已变更，请重新配对")
                        return
                    }
                    val isInterruptedAfterAck = e is DotApiException.StreamInterruptedAfterAck
                    val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(token)
                    val hostStillAlive = isInterruptedAfterAck || api.probeHealth(
                        baseUrl = base,
                        timeoutMs = 2500L,
                        expectedFingerprint = expectedFp
                    )
                    if (hostStillAlive) {
                        showStatusHint(
                            if (isInterruptedAfterAck) {
                                "电脑已收到并正在后台处理，结果将自动同步回来"
                            } else {
                                "电脑仍在忙碌处理中，稍后会自动同步回复"
                            }
                        )
                        schedulePostInterruptBootstrapPoll(base, token)
                        return
                    }
                    _uiState.update { it.copy(activeBaseUrl = null, routeKind = DotRouteKind.OFFLINE_QUEUE) }
                }
            }

            // Stage 19 Tier 1: Pure Kotlin Standalone Advisor (Solo, Manual Override, or Mac Offline auto-takeover)
            val standaloneCfg = _uiState.value.standaloneConfig
            val isSoloMode = _uiState.value.savedConnection == null
            if (confirmTierC == null && standaloneCfg.isReady && (standaloneCfg.preferStandaloneMode || isSoloMode || standaloneCfg.useWhenMacOffline)) {
                runStandaloneAdvisorTurn(
                    operationId = operationId,
                    trimmed = trimmed,
                    attachments = attachments,
                    optimisticAttachments = optimisticAttachments,
                    source = source,
                    scheduleItemId = scheduleItemId,
                    resolvedReplyId = resolvedReplyId,
                    nowIso = nowIso,
                    config = standaloneCfg,
                    hasPairedMac = !isSoloMode
                )
                return
            }

            // Offline / Solo queue fallback
            val summary = trimmed.ifEmpty { "图片待联机处理" }
            val queued = DotOfflineOutboxItem(
                id = operationId, text = trimmed, source = source, confirmTierC = confirmTierC,
                scheduleItemId = scheduleItemId, attachments = attachments.ifEmpty { null },
                replyToMessageId = resolvedReplyId
            )
            storage.outbox.enqueue(queued)
            val noteId = "local-${UUID.randomUUID().toString().take(8)}"
            val isSolo = _uiState.value.savedConnection == null
            val note = DotMemoryNote(
                id = noteId,
                text = summary,
                source = if (isSolo) "随手记" else "离线暂存待交办",
                createdAt = nowIso,
                relativeTime = "刚刚"
            )
            val replyText = if (isSolo) {
                "已替你记在本机随手记中：「$summary」。随时可在「连接」页配对电脑深办。"
            } else {
                "电脑当前合盖或暂未连通，这句话已安全存入 24 小时离线队列，一连上就会自动替你推进。"
            }
            _uiState.update { s ->
                val cleanMsgs = s.snapshot.messages.filterNot { it.id == "optimistic-$operationId" } + listOf(
                    DotChatMessage(role = "user", text = trimmed, createdAt = nowIso, attachments = optimisticAttachments),
                    DotChatMessage(role = "assistant", text = replyText, tier = "tier_a", createdAt = nowIso)
                )
                s.copy(
                    offlineOutboxCount = storage.outbox.loadItems().size,
                    snapshot = s.snapshot.copy(notes = listOf(note) + s.snapshot.notes, messages = cleanMsgs)
                )
            }
            storage.saveSnapshot(_uiState.value.snapshot)
            presentUndoBanner("已存入本机记事", localUndoAction = {
                storage.outbox.removeItems(setOf(operationId))
                _uiState.update { s ->
                    val nextSnap = s.snapshot.copy(notes = s.snapshot.notes.filterNot { it.id == noteId })
                    storage.saveSnapshot(nextSnap)
                    s.copy(offlineOutboxCount = storage.outbox.loadItems().size, snapshot = nextSnap)
                }
            })
        } finally {
            _uiState.update { it.copy(isSendingCommand = false) }
        }
    }

    private fun schedulePostInterruptBootstrapPoll(baseUrl: String, token: String) {
        postInterruptPollJob?.cancel()
        val baselineAssistantCount = _uiState.value.snapshot.messages.count { it.role == "assistant" }
        postInterruptPollJob = viewModelScope.launch {
            repeat(24) {
                delay(5000)
                if (_uiState.value.savedConnection?.token != token) return@launch
                val boot = runCatching { api.fetchBootstrap(baseUrl, token) }.getOrNull()
                val snap = boot?.snapshot
                if (snap != null) {
                    applySnapshot(snap)
                    if (snap.messages.count { it.role == "assistant" } > baselineAssistantCount) {
                        _uiState.update { it.copy(statusHint = null) }
                        return@launch
                    }
                }
            }
        }
    }

    private fun applyMainChunk(chunk: DotStreamChunk, requestId: String) {
        _uiState.update { s ->
            val live = s.liveStreamState ?: return@update s
            if (live.requestId != requestId) return@update s
            s.copy(liveStreamState = mergeChunk(chunk, live))
        }
    }

    private fun applySessionChunk(chunk: DotStreamChunk, dossierId: String, requestId: String) {
        _uiState.update { s ->
            val live = s.sessionStreams[dossierId] ?: return@update s
            if (live.requestId != requestId) return@update s
            s.copy(sessionStreams = s.sessionStreams + (dossierId to mergeChunk(chunk, live)))
        }
    }

    private fun mergeChunk(chunk: DotStreamChunk, live: DotLiveStreamState): DotLiveStreamState = when (chunk) {
        is DotStreamChunk.Ack, is DotStreamChunk.Done -> live
        is DotStreamChunk.ToolStart -> {
            val steps = live.toolSteps.toMutableList()
            val idx = steps.indexOfFirst { it.id == chunk.step.id }
            if (idx >= 0) steps[idx] = chunk.step else steps.add(chunk.step)
            live.copy(toolSteps = steps)
        }
        is DotStreamChunk.ToolDone -> {
            val steps = live.toolSteps.toMutableList()
            val idx = steps.indexOfFirst { it.id == chunk.step.id }
            if (idx >= 0) steps[idx] = chunk.step else steps.add(chunk.step)
            live.copy(toolSteps = steps)
        }
        is DotStreamChunk.TextDelta -> live.copy(text = live.text + chunk.delta)
        is DotStreamChunk.Widgets -> live.copy(widgets = chunk.widgets)
    }

    fun sessionDossier(id: String): DotDossier? =
        _uiState.value.snapshot.dossiers.firstOrNull { it.id == id } ?: _uiState.value.sessionDetails[id]

    fun sessionMessages(id: String): List<DotChatMessage> {
        val committed = sessionDossier(id)?.messages ?: _uiState.value.sessionDetails[id]?.messages.orEmpty()
        val pending = _uiState.value.pendingSessionMessages[id]
        return if (pending != null) committed + pending else committed
    }

    suspend fun loadSession(id: String): Boolean {
        val base = _uiState.value.activeBaseUrl ?: return false
        val token = _uiState.value.savedConnection?.token ?: return false
        return try {
            val detail = api.fetchSessionDetail(base, token, id)
            val d = detail.dossier ?: return false
            if (!detail.ok || d.id != id) return false
            val merged = d.copy(messages = detail.resolvedMessages)
            updateSession(merged)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun streamInSession(
        dossierId: String,
        text: String,
        attachments: List<DotOutgoingAttachment> = emptyList()
    ): Boolean {
        val clean = text.trim()
        val state = _uiState.value
        if ((clean.isEmpty() && attachments.isEmpty()) || state.sessionStreams.containsKey(dossierId) ||
            sessionDossier(dossierId)?.isArchivedSession == true
        ) {
            return false
        }
        val base = state.activeBaseUrl ?: run {
            _uiState.update { it.copy(sessionErrors = it.sessionErrors + (dossierId to "连上电脑后可继续这个会话。")) }
            return false
        }
        val token = state.savedConnection?.token ?: return false
        if (!state.hasGrantedAIConsent) {
            _uiState.update {
                it.copy(
                    pendingConsentCommand = DotPendingConsentCommand(
                        text = clean, source = "session", sessionId = dossierId, attachments = attachments
                    )
                )
            }
            return true
        }
        val requestId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(
                sessionErrors = it.sessionErrors - dossierId,
                sessionStreams = it.sessionStreams + (dossierId to DotLiveStreamState(requestId))
            )
        }
        return try {
            val canOpen = _uiState.value.sessionDetails.containsKey(dossierId) || loadSession(dossierId)
            if (!canOpen || sessionDossier(dossierId)?.isArchivedSession == true) {
                _uiState.update {
                    it.copy(sessionErrors = it.sessionErrors + (dossierId to "暂时无法打开这个会话，请检查电脑连接后重试。"))
                }
                return false
            }
            val optimisticAtts = if (attachments.isEmpty()) null else makeOptimisticAttachments(attachments, requestId)
            _uiState.update {
                it.copy(
                    pendingSessionMessages = it.pendingSessionMessages + (
                        dossierId to DotChatMessage(
                            id = requestId,
                            role = "user",
                            text = clean,
                            createdAt = Instant.now().toString(),
                            attachments = optimisticAtts
                        )
                        )
                )
            }
            val res = api.streamCommand(
                baseUrl = base, token = token, text = clean, source = "session",
                clientRequestId = requestId, operationId = requestId, sessionId = dossierId,
                attachments = attachments.ifEmpty { null }
            ) { chunk ->
                applySessionChunk(chunk, dossierId, requestId)
            }
            if (res.sessionId != null && res.sessionId != dossierId) {
                throw DotApiException.ServerError("会话已变化，请重新打开后重试。")
            }
            accept(res)
            val updatedDossier = res.dossier
            if (updatedDossier != null && updatedDossier.id == dossierId) {
                updateSession(updatedDossier.copy(messages = res.messages ?: updatedDossier.messages))
            } else if (res.messages != null) {
                sessionDossier(dossierId)?.let { updateSession(it.copy(messages = res.messages)) }
            } else {
                loadSession(dossierId)
            }
            true
        } catch (e: Exception) {
            _uiState.update {
                it.copy(sessionErrors = it.sessionErrors + (dossierId to (e.message ?: "发送回复失败")))
            }
            false
        } finally {
            _uiState.update {
                it.copy(
                    sessionStreams = it.sessionStreams - dossierId,
                    pendingSessionMessages = it.pendingSessionMessages - dossierId
                )
            }
        }
    }

    private fun updateSession(item: DotDossier) {
        _uiState.update { s ->
            val current = s.snapshot.dossiers.firstOrNull { it.id == item.id } ?: s.sessionDetails[item.id]
            val merged = item.copy(messages = item.messages ?: current?.messages)
            val nextDetails = s.sessionDetails + (item.id to merged)
            val nextDossiers = s.snapshot.dossiers.map { if (it.id == item.id) merged else it }
            val nextCarousel = s.snapshot.carouselCards.map { if (it.id == item.id) merged else it }
            s.copy(
                sessionDetails = nextDetails,
                snapshot = s.snapshot.copy(dossiers = nextDossiers, carouselCards = nextCarousel)
            )
        }
    }

    fun completeDossier(item: DotDossier) = setDossierArchived(item, true)
    fun reopenDossier(item: DotDossier) = setDossierArchived(item, false)

    private fun setDossierArchived(item: DotDossier, archived: Boolean) {
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("连上电脑后可${if (archived) "办妥" else "恢复"}这个会话")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        val key = "archive-${item.id}"
        if (!pendingRows.add(key)) return
        viewModelScope.launch {
            try {
                val res = api.actOnDossier(base, token, item.id, if (archived) "complete" else "reopen")
                accept(res)
                res.dossier?.let { updateSession(it) }
                if (archived && _uiState.value.navigationDossier?.id == item.id) {
                    _uiState.update { it.copy(navigationDossier = null) }
                }
                val label = if (archived) "已办妥并归档" else "已恢复到在办"
                if (res.undoToken != null) {
                    presentUndoBanner(label, undoToken = res.undoToken)
                } else {
                    showStatusHint(label)
                }
            } catch (e: Exception) {
                showStatusHint(e.message ?: "操作失败")
            } finally {
                pendingRows.remove(key)
            }
        }
    }

    fun dismissPrebakeDossier(item: DotDossier) = actOnPrebake(item, dismiss = true)
    fun adoptPrebakeDossier(item: DotDossier) = actOnPrebake(item, dismiss = false)

    private fun actOnPrebake(item: DotDossier, dismiss: Boolean) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching {
                val res = api.actOnDossier(base, token, item.id, if (dismiss) "dismiss_prebake" else "adopt_prebake")
                accept(res)
                showStatusHint(if (dismiss) "已忽略此项预办" else "已留用并加入在办")
            }.onFailure {
                showStatusHint(it.message ?: "操作失败")
            }
        }
    }

    fun interruptSession(dossier: DotDossier) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        val key = "stop-${dossier.id}"
        if (key in _uiState.value.busyDesktopControlIds) return
        _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds + key) }
        viewModelScope.launch {
            try {
                val res = api.controlSession(base, token, dossier.id, "interrupt")
                res.snapshot?.let { applySnapshot(it) }
                showStatusHint(if (res.ok) "已向电脑发出停止指令" else (res.error ?: "该会话当前未在运行"))
            } catch (_: Exception) {
                showStatusHint("发送停止指令失败")
            } finally {
                _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds - key) }
            }
        }
    }

    fun createDirectDesktopSession(workspaceTitle: String?, prompt: String, onCreated: (DotDossier) -> Unit = {}) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("电脑当前离线，连上后可直接发起工作区会话")
            return
        }
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val res = api.createDirectSession(base, token, workspaceTitle, clean)
                res.snapshot?.let { applySnapshot(it) }
                val created = res.dossier ?: res.sessionId?.let { sid ->
                    _uiState.value.snapshot.dossiers.firstOrNull { it.id == sid }
                }
                if (res.ok && created != null) {
                    _uiState.update { it.copy(navigationDossier = created) }
                    showStatusHint("已在电脑「${created.editorialWorkspaceTitle}」发起新会话")
                    onCreated(created)
                } else {
                    showStatusHint(res.error ?: "发起新会话失败")
                }
            } catch (_: Exception) {
                showStatusHint("无法连接电脑发起新会话")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun respondToDesktopApproval(input: DotPendingDesktopInput, approve: Boolean) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        if (input.id in _uiState.value.busyDesktopControlIds) return
        _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds + input.id) }
        viewModelScope.launch {
            try {
                val res = api.controlSession(
                    baseUrl = base, token = token, sessionId = input.sessionId,
                    action = if (approve) "approve" else "reject",
                    callId = input.callId, approvalId = input.approvalId
                )
                if (res.snapshot != null) {
                    applySnapshot(res.snapshot)
                } else if (res.ok) {
                    _uiState.update { s ->
                        s.copy(snapshot = s.snapshot.copy(pendingInputs = s.snapshot.pendingInputs.filterNot { it.id == input.id }))
                    }
                }
                showStatusHint(if (res.ok) (if (approve) "已允许电脑端继续执行" else "已拒绝该次工具操作") else (res.error ?: "状态已变化"))
            } catch (e: DotApiException.ServerError) {
                showStatusHint(e.message ?: "桌面审批状态已变化，请稍后刷新")
                runCatching { api.fetchBootstrap(base, token) }.getOrNull()?.snapshot?.let { applySnapshot(it) }
            } catch (e: DotApiException.Unauthorized) {
                showStatusHint(e.message ?: "电脑配对凭证已变更，请重新配对")
            } catch (_: Exception) {
                showStatusHint("无法发送审批指令，请检查电脑连接")
            } finally {
                _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds - input.id) }
            }
        }
    }

    fun answerDesktopQuestion(input: DotPendingDesktopInput, answers: List<DotDesktopQuestionAnswer>) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        val callId = input.callId?.takeIf { it.isNotBlank() } ?: return
        if (input.id in _uiState.value.busyDesktopControlIds) return
        _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds + input.id) }
        viewModelScope.launch {
            try {
                val res = api.answerSessionQuestion(base, token, input.sessionId, callId, answers)
                if (res.snapshot != null) {
                    applySnapshot(res.snapshot)
                } else if (res.ok) {
                    _uiState.update { s ->
                        s.copy(snapshot = s.snapshot.copy(pendingInputs = s.snapshot.pendingInputs.filterNot { it.id == input.id }))
                    }
                }
                showStatusHint(if (res.ok) "已将回答发回电脑会话" else (res.error ?: "提问已关闭"))
            } catch (e: DotApiException.ServerError) {
                showStatusHint(e.message ?: "该提问已关闭或状态变化")
                runCatching { api.fetchBootstrap(base, token) }.getOrNull()?.snapshot?.let { applySnapshot(it) }
            } catch (e: DotApiException.Unauthorized) {
                showStatusHint(e.message ?: "电脑配对凭证已变更，请重新配对")
            } catch (_: Exception) {
                showStatusHint("提交回答失败，请检查电脑连接")
            } finally {
                _uiState.update { it.copy(busyDesktopControlIds = it.busyDesktopControlIds - input.id) }
            }
        }
    }

    suspend fun quickAddReminder(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        return if (base != null && token != null) {
            try {
                val res = api.actReminder(base, token, action = "add", text = clean, timeLabel = "随时", sourceLabel = "随记")
                accept(res)
                true
            } catch (e: Exception) {
                showStatusHint(e.message ?: "记下提醒失败")
                false
            }
        } else {
            val item = DotReminderItem(id = "local-${UUID.randomUUID()}", timeLabel = "随时", text = clean, sourceLabel = "随记")
            val next = _uiState.value.snapshot.copy(reminders = listOf(item) + _uiState.value.snapshot.reminders)
            applySnapshot(next)
            true
        }
    }

    fun toggleReminder(item: DotReminderItem) {
        val key = "reminder-${item.id}"
        if (!pendingRows.add(key)) return
        val localOnly = item.id.startsWith("local-")
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        if (!localOnly && (base == null || token == null)) {
            pendingRows.remove(key)
            showStatusHint("连上电脑后可勾销这条提醒")
            return
        }
        viewModelScope.launch {
            try {
                if (!localOnly && base != null && token != null) {
                    val res = api.actReminder(base, token, action = "toggle", id = item.id)
                    accept(res)
                    res.undoToken?.let { presentUndoBanner("已勾销提醒", undoToken = it) }
                } else {
                    setLocalReminderDone(item.id, !item.done)
                    presentUndoBanner("已勾销提醒", localUndoAction = {
                        setLocalReminderDone(item.id, item.done)
                    })
                }
            } catch (e: Exception) {
                showStatusHint(e.message ?: "勾销提醒失败")
            } finally {
                pendingRows.remove(key)
            }
        }
    }

    private fun setLocalReminderDone(id: String, done: Boolean) {
        val next = _uiState.value.snapshot.copy(
            reminders = _uiState.value.snapshot.reminders.map { if (it.id == id) it.copy(done = done) else it }
        )
        applySnapshot(next)
    }

    suspend fun addMemoryItem(text: String, category: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val item = DotMemoryItem(
            id = "local-${UUID.randomUUID()}",
            text = clean,
            active = true,
            category = category,
            sourceKind = "manual",
            provenance = "在手机手动记下",
            updatedAt = Instant.now().toString(),
            relativeTime = "刚刚"
        )
        return saveMemoryItem(item, isNew = true)
    }

    suspend fun toggleMemoryItem(item: DotMemoryItem): Boolean = saveMemoryItem(item, active = !item.active)
    suspend fun deleteMemoryItem(item: DotMemoryItem): Boolean = saveMemoryItem(item, remove = true)
    suspend fun updateMemoryItem(item: DotMemoryItem, text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (clean == item.text) return true
        return saveMemoryItem(item, replacementText = clean)
    }

    private suspend fun saveMemoryItem(
        item: DotMemoryItem,
        active: Boolean? = null,
        remove: Boolean = false,
        isNew: Boolean = false,
        replacementText: String? = null
    ): Boolean {
        val key = if (isNew) "memory-add" else "memory-${item.id}"
        if (!pendingRows.add(key)) return false
        return try {
            val base = _uiState.value.activeBaseUrl
            val token = _uiState.value.savedConnection?.token
            val message = when {
                remove -> "已忘掉这条记忆"
                isNew -> "已记下"
                replacementText != null -> "已更新这条记忆"
                active == true -> "已恢复这条记忆"
                else -> "已暂停这条记忆"
            }
            if (base != null && token != null && (isNew || !item.id.startsWith("local-"))) {
                val res = api.upsertMemoryItem(
                    baseUrl = base, token = token, id = if (isNew) null else item.id,
                    text = if (isNew) item.text else replacementText,
                    active = active, remove = remove,
                    category = if (isNew) item.category else null,
                    provenance = if (isNew) item.provenance else null,
                    sourceKind = if (isNew) item.sourceKind else null
                )
                accept(res)
                res.undoToken?.let { presentUndoBanner(message, undoToken = it) }
                true
            } else {
                val prev = _uiState.value.snapshot
                val changed = item.copy(
                    active = active ?: item.active,
                    replacedOld = if (replacementText != null) item.text else item.replacedOld,
                    text = replacementText ?: item.text,
                    provenance = if (replacementText != null) "在手机手动更新" else item.provenance,
                    updatedAt = if (replacementText != null) Instant.now().toString() else item.updatedAt,
                    relativeTime = if (replacementText != null) "刚刚" else item.relativeTime,
                    tagBadge = if (replacementText != null) "已更新" else item.tagBadge
                )
                val nextItems = prev.memoryItems.filterNot { it.id == item.id }.let {
                    if (remove) it else listOf(changed) + it
                }
                applySnapshot(prev.copy(memoryItems = nextItems))
                presentUndoBanner(message, localUndoAction = { applySnapshot(prev) })
                true
            }
        } catch (e: Exception) {
            showStatusHint(e.message ?: "保存记忆失败")
            false
        } finally {
            pendingRows.remove(key)
        }
    }

    suspend fun addRoutineFromText(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val base = _uiState.value.activeBaseUrl ?: run {
            showStatusHint("连上电脑后可创建定时例行")
            return false
        }
        val token = _uiState.value.savedConnection?.token ?: return false
        return try {
            val res = api.manageRoutine(base, token, buildJsonObject { put("text", clean) })
            accept(res)
            showStatusHint("已设为例行")
            true
        } catch (e: Exception) {
            showStatusHint(e.message ?: "设置例行失败")
            false
        }
    }

    fun toggleRoutine(routine: DotRoutine) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching {
                val res = api.manageRoutine(base, token, buildJsonObject {
                    put("id", routine.id)
                    put("active", !routine.active)
                })
                accept(res)
            }.onFailure { showStatusHint(it.message ?: "修改例行失败") }
        }
    }

    fun runRoutineNow(routineId: String) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val res = api.manageRoutine(base, token, buildJsonObject {
                    put("id", routineId)
                    put("action", "run_now")
                })
                accept(res)
                showStatusHint(res.reply ?: "已试跑例行，可查看执行回执")
            } catch (e: Exception) {
                showStatusHint(e.message ?: "试跑例行失败")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun selectChoiceChip(messageId: String?, dossierId: String?, widgetId: String, option: DotChoiceOption) {
        if (dossierId != null) {
            val prompt = option.prompt.trim().ifEmpty { option.label }
            viewModelScope.launch { streamInSession(dossierId, prompt) }
            return
        }
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        _uiState.update { s ->
            val updatedMsgs = s.snapshot.messages.map { m ->
                if (messageId != null && m.id != messageId) m else {
                    m.copy(widgets = m.widgets?.map { w ->
                        if (w.id == widgetId) w.copy(selectedOptionId = option.id) else w
                    })
                }
            }
            s.copy(snapshot = s.snapshot.copy(messages = updatedMsgs))
        }
        if (base != null && token != null) {
            viewModelScope.launch {
                _uiState.update { it.copy(isSendingCommand = true) }
                try {
                    val payload = buildJsonObject {
                        put("action", "choice_select")
                        put("widgetId", widgetId)
                        put("optionId", option.id)
                        if (messageId != null) put("messageId", messageId)
                    }
                    val res = api.actOnWidget(base, token, payload)
                    res.snapshot?.let { applySnapshot(it) }
                } catch (e: Exception) {
                    showStatusHint(e.message ?: "选择失败")
                } finally {
                    _uiState.update { it.copy(isSendingCommand = false) }
                }
            }
        } else {
            submitCommand(option.prompt.trim().ifEmpty { option.label }, source = "choice_chip")
        }
    }

    fun tuneDraft(dossierId: String, presetId: String) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val res = api.actOnWidget(base, token, buildJsonObject {
                    put("action", "draft_tune")
                    put("dossierId", dossierId)
                    put("tunePreset", presetId)
                })
                res.snapshot?.let { applySnapshot(it) }
                showStatusHint(res.reply ?: "已微调口径")
            } catch (e: Exception) {
                showStatusHint(e.message ?: "微调口径失败")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun saveStandaloneEndpointConfig(config: DotStandaloneEndpointConfig) {
        storage.saveStandaloneEndpoint(config)
        _uiState.update { it.copy(standaloneConfig = config) }
        showStatusHint(if (config.isReady) "本机独立接口已启用" else "已保存本机接口配置")
    }

    fun setPreferStandaloneMode(enabled: Boolean) {
        val next = _uiState.value.standaloneConfig.copy(preferStandaloneMode = enabled)
        storage.saveStandaloneEndpoint(next)
        _uiState.update { it.copy(standaloneConfig = next) }
        showStatusHint(if (enabled) "已切为手机独立模式" else "已恢复优先连接电脑")
    }

    fun clearStandaloneEndpointConfig() {
        storage.clearStandaloneEndpoint()
        _uiState.update { it.copy(standaloneConfig = DotStandaloneEndpointConfig()) }
        showStatusHint("已清除本机独立接口")
    }

    suspend fun probeStandaloneEndpointConfig(config: DotStandaloneEndpointConfig): DotStandaloneProbeResult =
        standaloneSSEClient.probeConnection(config)

    fun reloadVaultSecretSummaries() {
        _uiState.update { it.copy(vaultSecretSummaries = storage.loadVaultSecrets().map { e -> e.summary() }) }
    }

    fun saveVaultSecret(entry: DotVaultSecretEntry) {
        storage.upsertVaultSecret(entry)
        reloadVaultSecretSummaries()
        showStatusHint("已加密存入「${entry.displayName}」凭据")
        syncDeviceCapabilitiesToBridge()
    }

    fun toggleVaultSecret(id: String, enabled: Boolean) {
        val updated = storage.loadVaultSecrets().map {
            if (it.id == id) it.copy(enabled = enabled, updatedAt = java.time.Instant.now().toString()) else it
        }
        storage.saveVaultSecrets(updated)
        reloadVaultSecretSummaries()
        syncDeviceCapabilitiesToBridge()
    }

    fun deleteVaultSecret(id: String) {
        storage.deleteVaultSecret(id)
        reloadVaultSecretSummaries()
        showStatusHint("已从本机凭据库移除该条目")
        syncDeviceCapabilitiesToBridge()
    }

    suspend fun probeVaultSecret(entry: DotVaultSecretEntry): DotStandaloneProbeResult =
        vaultHttpClient.probe(entry)

    fun stageLocalDocument(doc: DotStagedLocalDocument?) {
        _uiState.update { it.copy(stagedLocalDocument = doc) }
    }

    fun refreshLocalCapabilitiesState() {
        _uiState.update {
            it.copy(
                mountedFolders = workspaceFolderManager.listMountedFolders(),
                knowledgeDocCount = runCatching { knowledgeIndex.count() }.getOrDefault(it.knowledgeDocCount)
            )
        }
    }

    fun mountWorkspaceFolder(treeUri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { workspaceFolderManager.mountFolder(treeUri) }
            res.onSuccess { folder ->
                refreshLocalCapabilitiesState()
                showStatusHint("已挂载本机目录「${folder.name}」")
            }.onFailure { err ->
                showStatusHint(err.message ?: "挂载目录未完成")
            }
        }
    }

    fun unmountWorkspaceFolder(id: String) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { workspaceFolderManager.unmountFolder(id) }
            refreshLocalCapabilitiesState()
            if (removed) showStatusHint("已移除该挂载目录")
        }
    }

    fun clearLocalKnowledgeIndex() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { knowledgeIndex.clearAll() }
            refreshLocalCapabilitiesState()
            showStatusHint("已清空本机知识库索引")
        }
    }

    fun stopSpeakingMessage() {
        runCatching { ttsMediaPlayer?.stop(); ttsMediaPlayer?.release() }
        ttsMediaPlayer = null
        _uiState.update { it.copy(speakingMessageId = null) }
    }

    fun toggleSpeakMessage(messageId: String, text: String) {
        if (_uiState.value.speakingMessageId == messageId) {
            stopSpeakingMessage()
            return
        }
        val cfg = _uiState.value.standaloneConfig
        if (!cfg.isReady || !cfg.supportsStandardToolSuite) {
            showStatusHint("请先在「连接 → 本机独立接口」填入访问令牌")
            return
        }
        stopSpeakingMessage()
        _uiState.update { it.copy(speakingMessageId = messageId) }
        viewModelScope.launch {
            runCatching {
                val wav = standaloneSSEClient.synthesizeSpeechWav(cfg, text, cfg.ttsVoice)
                val tmp = java.io.File(appContext.cacheDir, "dot-tts-${UUID.randomUUID().toString().take(8)}.wav")
                tmp.writeBytes(wav)
                if (_uiState.value.speakingMessageId != messageId) {
                    tmp.delete()
                    return@runCatching
                }
                val mp = MediaPlayer()
                mp.setDataSource(tmp.absolutePath)
                mp.setOnCompletionListener {
                    runCatching { mp.release() }
                    tmp.delete()
                    if (ttsMediaPlayer === mp) ttsMediaPlayer = null
                    _uiState.update { if (it.speakingMessageId == messageId) it.copy(speakingMessageId = null) else it }
                }
                mp.prepare()
                ttsMediaPlayer = mp
                mp.start()
            }.onFailure { err ->
                _uiState.update { if (it.speakingMessageId == messageId) it.copy(speakingMessageId = null) else it }
                showStatusHint(err.message ?: "语音朗读暂不可用")
            }
        }
    }

    private fun mergeLocalStandaloneArtifacts(snap: DotDashboardSnapshot): DotDashboardSnapshot {
        val localState = storage.standaloneStore.loadState()
        val existingMemIds = snap.memoryItems.map { it.id }.toSet()
        val extraMems = localState.memories.filter { it.active && it.id !in existingMemIds }.map { it.asDotMemoryItem() }
        val existingOutputs = snap.recentOutputs.orEmpty()
        val existingOutputIds = existingOutputs.map { it.id }.toSet()
        val extraOutputs = localState.documents.mapNotNull { doc ->
            val oid = "out-solo-${doc.id}"
            if (oid in existingOutputIds) null else DotOutputItem(
                id = oid,
                kind = "document",
                title = doc.title,
                summary = doc.summary,
                excerpt = doc.summary,
                workspaceTitle = "手机随手文稿",
                sourceId = doc.id,
                wordCount = doc.markdown.length,
                updatedAt = doc.updatedAt,
                hasFullMarkdown = true,
                markdown = doc.markdown
            )
        }
        return snap.copy(
            messages = DotStandaloneLocalStore.mergeMessages(snap.messages, localState.messages),
            memoryItems = if (extraMems.isEmpty()) snap.memoryItems else extraMems + snap.memoryItems,
            recentOutputs = if (extraOutputs.isEmpty()) snap.recentOutputs else extraOutputs + existingOutputs
        )
    }

    private suspend fun mergeStandaloneDataToMacIfNeeded(baseUrl: String, token: String) {
        val payload = storage.standaloneStore.buildPendingMergePayload() ?: return
        val resp = runCatching { api.mergeSoloData(baseUrl, token, payload) }.getOrNull() ?: return
        if (!resp.ok) return
        storage.standaloneStore.markMerged(
            memoryIds = payload.memories.map { it.id }.toSet(),
            documentIds = payload.documents.map { it.id }.toSet()
        )
        resp.snapshot?.let { applySnapshot(it) }
    }

    private suspend fun runStandaloneAdvisorTurn(
        operationId: String,
        trimmed: String,
        attachments: List<DotOutgoingAttachment>,
        optimisticAttachments: List<DotChatAttachment>?,
        source: String,
        scheduleItemId: String?,
        resolvedReplyId: String?,
        nowIso: String,
        config: DotStandaloneEndpointConfig,
        hasPairedMac: Boolean
    ) {
        val soloUserMsg = DotChatMessage(
            id = "solo-msg-u-$operationId",
            role = "user",
            text = trimmed,
            createdAt = nowIso,
            attachments = optimisticAttachments
        )
        storage.standaloneStore.appendMessage(soloUserMsg)
        _uiState.update { s ->
            val withoutOpt = s.snapshot.messages.filterNot { it.id == "optimistic-$operationId" }
            val merged = DotStandaloneLocalStore.mergeMessages(withoutOpt, listOf(soloUserMsg))
            s.copy(
                snapshot = s.snapshot.copy(messages = merged),
                liveStreamState = DotLiveStreamState(requestId = operationId)
            )
        }
        val pendingDoc = _uiState.value.stagedLocalDocument
        if (pendingDoc != null) {
            _uiState.update { it.copy(stagedLocalDocument = null) }
        }
        try {
            val uploadedFileIds = mutableListOf<String>()
            var effectiveUserText = trimmed
            if (pendingDoc != null) {
                _uiState.update { s ->
                    val live = s.liveStreamState ?: return@update s
                    s.copy(liveStreamState = live.copy(toolSteps = listOf(DotAgentToolStep(id = "solo-doc-up", label = "解析文档附件", status = "run", detail = pendingDoc.fileName))))
                }
                if (config.supportsStandardToolSuite) {
                    val fid = standaloneSSEClient.uploadDocumentFile(config, pendingDoc.bytes, pendingDoc.fileName, pendingDoc.mimeType)
                    uploadedFileIds.add(fid)
                    effectiveUserText = if (effectiveUserText.isBlank()) {
                        "请精读我附上的文档「${pendingDoc.fileName}」，提炼重点、待办和关键时间点。"
                    } else {
                        "【附上文档：${pendingDoc.fileName}】\n$effectiveUserText"
                    }
                } else {
                    val plain = pendingDoc.bytes.take(24_000).toByteArray().toString(Charsets.UTF_8)
                    effectiveUserText += "\n\n<attached_document name=\"${pendingDoc.fileName}\">\n$plain\n</attached_document>"
                }
            }

            val outcome = DotStandaloneAdvisorRunner.runTurn(
                userText = effectiveUserText,
                attachments = attachments,
                uploadedFileIds = uploadedFileIds,
                config = config,
                snapshot = _uiState.value.snapshot,
                hasPairedMac = hasPairedMac,
                deviceHub = deviceHub,
                localStore = storage.standaloneStore,
                sseClient = standaloneSSEClient,
                appContext = appContext,
                workspaceFolderManager = workspaceFolderManager,
                knowledgeIndex = knowledgeIndex,
                vaultSecrets = storage.loadVaultSecrets(),
                vaultHttpClient = vaultHttpClient,
                onTextDelta = { delta ->
                    _uiState.update { s ->
                        val live = s.liveStreamState ?: return@update s
                        if (live.requestId != operationId) return@update s
                        s.copy(liveStreamState = live.copy(text = live.text + delta))
                    }
                },
                onToolStepUpdate = { steps ->
                    _uiState.update { s ->
                        val live = s.liveStreamState ?: return@update s
                        if (live.requestId != operationId) return@update s
                        s.copy(liveStreamState = live.copy(toolSteps = steps))
                    }
                    if (steps.isNotEmpty()) {
                        val running = steps.lastOrNull { it.status == "run" } ?: steps.last()
                        val doneCount = steps.count { it.status == "done" }
                        DotLiveGuardService.notifyStandaloneProgress(
                            context = appContext,
                            stepLabel = running.label,
                            completedSteps = doneCount.coerceAtLeast(1),
                            totalSteps = steps.size
                        )
                    }
                },
                onWidgetAdded = { widget ->
                    _uiState.update { s ->
                        val live = s.liveStreamState ?: return@update s
                        if (live.requestId != operationId) return@update s
                        if (live.widgets.any { it.id == widget.id }) return@update s
                        s.copy(liveStreamState = live.copy(widgets = live.widgets + widget))
                    }
                }
            )
            outcome.queuedMacTasks.forEach { (taskText, _) ->
                storage.outbox.enqueue(
                    DotOfflineOutboxItem(
                        id = "$operationId-mac-${UUID.randomUUID().toString().take(6)}",
                        text = taskText,
                        source = source,
                        scheduleItemId = scheduleItemId,
                        attachments = attachments.ifEmpty { null },
                        replyToMessageId = resolvedReplyId
                    )
                )
            }
            val replyMsg = DotChatMessage(
                id = "solo-msg-a-${UUID.randomUUID().toString().take(12)}",
                role = "assistant",
                text = outcome.replyText,
                tier = "tier_a",
                createdAt = Instant.now().toString(),
                attachments = outcome.attachments.ifEmpty { null },
                toolSteps = outcome.toolSteps.ifEmpty { null },
                widgets = outcome.widgets.ifEmpty { null }
            )
            storage.standaloneStore.appendMessage(replyMsg)
            _uiState.update { s ->
                val mergedMsgs = DotStandaloneLocalStore.mergeMessages(s.snapshot.messages, listOf(replyMsg))
                val baseSnap = s.snapshot.copy(messages = mergedMsgs)
                val nextSnap = if (outcome.mutatedLocalStore) mergeLocalStandaloneArtifacts(baseSnap) else baseSnap
                s.copy(
                    liveStreamState = null,
                    offlineOutboxCount = storage.outbox.loadItems().size,
                    knowledgeDocCount = if (outcome.mutatedKnowledge) runCatching { knowledgeIndex.count() }.getOrDefault(s.knowledgeDocCount) else s.knowledgeDocCount,
                    snapshot = nextSnap
                )
            }
            storage.saveSnapshot(_uiState.value.snapshot)
            if (outcome.toolSteps.isNotEmpty()) {
                val receiptLine = outcome.replyText.lineSequence().firstOrNull { it.isNotBlank() } ?: "本机多步处理已完成"
                DotLiveGuardService.notifyStandaloneComplete(appContext, receiptLine)
            }
            if (outcome.mutatedCalendar) {
                syncAuthorizedCalendarSilentlyIfConnected()
            }
            if (config.voiceReplyEnabled && config.supportsStandardToolSuite) {
                toggleSpeakMessage(replyMsg.id, outcome.replyText)
            }
        } catch (e: Exception) {
            val errMsg = DotChatMessage(
                id = "solo-msg-e-${UUID.randomUUID().toString().take(12)}",
                role = "assistant",
                text = "本机独立接口暂未连通：${e.message ?: "请检查网络"}\n可在「连接 → 本机独立接口」核对端点地址或令牌。",
                tier = "tier_a",
                createdAt = Instant.now().toString()
            )
            storage.standaloneStore.appendMessage(errMsg)
            _uiState.update { s ->
                s.copy(
                    liveStreamState = null,
                    snapshot = s.snapshot.copy(
                        messages = DotStandaloneLocalStore.mergeMessages(s.snapshot.messages, listOf(errMsg))
                    )
                )
            }
            storage.saveSnapshot(_uiState.value.snapshot)
            showStatusHint(e.message ?: "本机独立接口调用失败")
        }
    }

    private fun updateConfirmWidgetInPlace(actionId: String, status: String, receiptText: String, followUpWidget: DotUIWidget? = null) {
        storage.standaloneStore.updateWidgetStatus(actionId, status, receiptText, followUpWidget)
        _uiState.update { s ->
            val updatedMessages = s.snapshot.messages.map { msg ->
                val widgets = msg.widgets ?: return@map msg
                if (widgets.none { it.actionId == actionId }) return@map msg
                val nextWidgets = widgets.map { w ->
                    if (w.actionId == actionId) w.copy(status = status, receiptText = receiptText) else w
                } + listOfNotNull(followUpWidget)
                msg.copy(widgets = nextWidgets)
            }
            val nextSnap = s.snapshot.copy(messages = updatedMessages)
            storage.saveSnapshot(nextSnap)
            s.copy(snapshot = nextSnap)
        }
    }

    fun confirmActionWidget(widget: DotUIWidget) {
        val actionId = widget.actionId?.takeIf { it.isNotEmpty() } ?: return
        if (actionId in _uiState.value.executingActionIds) return
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        viewModelScope.launch {
            _uiState.update { it.copy(executingActionIds = it.executingActionIds + actionId) }
            try {
                if (widget.actionType == "local_vault_http" || widget.actionType == "ios_vault_http") {
                    val isBridgeAction = widget.actionType == "ios_vault_http"
                    val secretRef = widget.payload?.get("secretRef").orEmpty()
                    val allEntries = storage.loadVaultSecrets()
                    val allSecrets = allEntries.map { it.secretValue }
                    val entry = allEntries.firstOrNull { it.enabled && it.id == secretRef }
                    if (entry == null) {
                        val err = "未在凭据库找到已启用的「$secretRef」"
                        updateConfirmWidgetInPlace(actionId, "failed", err)
                        showStatusHint(err)
                        return@launch
                    }
                    val method = widget.payload?.get("method") ?: "POST"
                    val url = widget.payload?.get("url")
                    val body = widget.payload?.get("body")?.takeIf { it.isNotEmpty() }
                    val contentType = widget.payload?.get("contentType")?.takeIf { it.isNotEmpty() }
                    val headersJson = widget.payload?.get("headersJson").orEmpty()
                    val extraHeaders = runCatching {
                        Json.parseToJsonElement(headersJson).jsonObject.mapNotNull { (k, v) ->
                            v.jsonPrimitive.contentOrNull?.let { k to it }
                        }.toMap()
                    }.getOrNull()
                    runCatching {
                        vaultHttpClient.executeHttp(
                            entry = entry,
                            methodRaw = method,
                            urlOrPath = url,
                            body = body,
                            contentType = contentType,
                            extraCallerHeaders = extraHeaders,
                            allSecrets = allSecrets
                        )
                    }.onSuccess { res ->
                        val receipt = if (res.ok) "${entry.displayName} 已发出（HTTP ${res.statusCode}）" else res.summary
                        updateConfirmWidgetInPlace(actionId, if (res.ok) "executed" else "failed", receipt)
                        if (isBridgeAction && res.ok && base != null && token != null) {
                            runCatching {
                                api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                            }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                        }
                        showStatusHint(receipt)
                    }.onFailure { err ->
                        val clean = DotVaultSecurityGuard.redactSecrets(err.message ?: "请求失败", allSecrets)
                        updateConfirmWidgetInPlace(actionId, "failed", clean)
                        showStatusHint(clean)
                    }
                    return@launch
                }
                if (widget.actionType == "local_vault_mcp" || widget.actionType == "ios_vault_mcp") {
                    val isBridgeAction = widget.actionType == "ios_vault_mcp"
                    val secretRef = widget.payload?.get("secretRef").orEmpty()
                    val allEntries = storage.loadVaultSecrets()
                    val allSecrets = allEntries.map { it.secretValue }
                    val entry = allEntries.firstOrNull { it.enabled && it.id == secretRef && it.kind == "mcp" }
                    if (entry == null) {
                        val err = "未在凭据库找到已启用的 MCP 服务「$secretRef」"
                        updateConfirmWidgetInPlace(actionId, "failed", err)
                        showStatusHint(err)
                        return@launch
                    }
                    val action = widget.payload?.get("action") ?: "call_tool"
                    val toolName = widget.payload?.get("toolName")?.takeIf { it.isNotEmpty() }
                    val argsObj = runCatching {
                        Json.parseToJsonElement(widget.payload?.get("argsJson") ?: "{}").jsonObject
                    }.getOrElse { buildJsonObject {} }
                    runCatching {
                        vaultHttpClient.callMcp(entry, action, toolName, argsObj, allSecrets)
                    }.onSuccess { res ->
                        updateConfirmWidgetInPlace(actionId, if (res.ok) "executed" else "failed", res.summary)
                        if (isBridgeAction && res.ok && base != null && token != null) {
                            runCatching {
                                api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = res.summary)
                            }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                        }
                        showStatusHint(res.summary)
                    }.onFailure { err ->
                        val clean = DotVaultSecurityGuard.redactSecrets(err.message ?: "MCP 调用失败", allSecrets)
                        updateConfirmWidgetInPlace(actionId, "failed", clean)
                        showStatusHint(clean)
                    }
                    return@launch
                }
                if (widget.actionType == "local_workspace_write") {
                    val rawArgs = widget.payload?.get("argsJson") ?: "{}"
                    val argsObj = runCatching { Json.parseToJsonElement(rawArgs).jsonObject }.getOrElse { buildJsonObject {} }
                    val folder = argsObj["folder"]?.jsonPrimitive?.contentOrNull
                    val path = argsObj["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val content = argsObj["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val mode = argsObj["mode"]?.jsonPrimitive?.contentOrNull ?: "overwrite"
                    val res = withContext(Dispatchers.IO) {
                        workspaceFolderManager.writeFile(folder, path, content, mode)
                    }
                    val ok = res.isSuccess
                    val receipt = res.fold(
                        onSuccess = { w -> "已覆盖写入 ${w.folderName}/${w.relativePath}（${w.bytesWritten} B）" },
                        onFailure = { err -> err.message ?: "覆盖写入失败" }
                    )
                    updateConfirmWidgetInPlace(
                        actionId = actionId,
                        status = if (ok) "executed" else "failed",
                        receiptText = receipt
                    )
                    showStatusHint(receipt)
                    return@launch
                }
                if (widget.actionType == "local_device_tool") {
                    val toolName = widget.payload?.get("tool").orEmpty()
                    val rawArgs = widget.payload?.get("argsJson") ?: "{}"
                    val argsObj = runCatching { Json.parseToJsonElement(rawArgs).jsonObject }.getOrElse { buildJsonObject {} }
                    val req = DotDeviceToolRequest(
                        requestId = actionId,
                        operationId = actionId,
                        tool = toolName,
                        args = argsObj
                    )
                    val out = deviceHub.execute(req)
                    val receipt = out.error
                        ?: out.result?.get("summary")?.jsonPrimitive?.contentOrNull
                        ?: out.result?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: if (out.ok) "已在本机核验落盘" else "本机执行未完成"
                    updateConfirmWidgetInPlace(
                        actionId = actionId,
                        status = if (out.ok) "executed" else "failed",
                        receiptText = receipt,
                        followUpWidget = out.widget
                    )
                    if (out.ok && toolName.startsWith("calendar.")) {
                        syncAuthorizedCalendarSilentlyIfConnected()
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                _uiState.update { it.copy(isBusy = true) }
                if (widget.actionType == "ios_calendar_event") {
                    val payload = widget.payload.orEmpty()
                    val receipt = calendarManager.createCalendarEvent(
                        title = payload["title"] ?: widget.title ?: "待办日程",
                        startIso = payload["startIso"],
                        endIso = payload["endIso"],
                        notes = payload["notes"],
                        location = payload["location"]
                    )
                    if (base != null && token != null) {
                        runCatching {
                            api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                        }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                        syncAuthorizedCalendarSilentlyIfConnected()
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                if (widget.actionType == "ios_reminder") {
                    val title = widget.payload?.get("title") ?: widget.title ?: "Dot 提醒"
                    quickAddReminder(title)
                    val receipt = "已写入手机随手办「$title」"
                    if (base != null && token != null) {
                        runCatching {
                            api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                        }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                if (widget.actionType == "ios_alarm") {
                    val receipt = deviceHub.createAlarmFromConfirm(widget.payload.orEmpty())
                    if (base != null && token != null) {
                        runCatching {
                            api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                        }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                if (widget.actionType == "ios_shortcut") {
                    val receipt = deviceHub.executeShortcutFromConfirm(widget.payload.orEmpty())
                    if (base != null && token != null) {
                        runCatching {
                            api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                        }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                if (widget.actionType == "ios_combo") {
                    val receipt = deviceHub.executeComboFromConfirm(widget.payload.orEmpty())
                    if (base != null && token != null) {
                        runCatching {
                            api.confirmPendingAction(base, token, actionId, "approve", clientExecuted = true, receiptText = receipt)
                        }.getOrNull()?.snapshot?.let { applySnapshot(it) }
                    }
                    showStatusHint(receipt)
                    return@launch
                }
                if (base == null || token == null) {
                    showStatusHint("需连接电脑工作台执行该动作")
                    return@launch
                }
                val res = api.confirmPendingAction(base, token, actionId, "approve")
                res.snapshot?.let { applySnapshot(it) }
                res.reply?.takeIf { it.isNotEmpty() }?.let { showStatusHint(it) }
            } catch (e: Exception) {
                showStatusHint(e.message ?: "执行动作失败")
            } finally {
                _uiState.update { it.copy(isBusy = false, executingActionIds = it.executingActionIds - actionId) }
            }
        }
    }

    fun cancelActionWidget(widget: DotUIWidget) {
        val actionId = widget.actionId?.takeIf { it.isNotEmpty() } ?: return
        val base = _uiState.value.activeBaseUrl
        val token = _uiState.value.savedConnection?.token
        updateConfirmWidgetInPlace(actionId, "cancelled", "已取消")
        viewModelScope.launch {
            if (base != null && token != null) {
                runCatching {
                    api.confirmPendingAction(base, token, actionId, "cancel")
                }.getOrNull()?.snapshot?.let { applySnapshot(it) }
            }
            showStatusHint("已取消该动作")
        }
    }

    fun refreshConnectors() {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            runCatching { api.fetchConnectors(base, token) }.onSuccess { res ->
                if (res.ok) {
                    _uiState.update { it.copy(connectorLedger = res) }
                    res.snapshot?.let { applySnapshot(it) }
                }
            }
        }
    }

    fun toggleConnector(id: String, enabled: Boolean? = null, contextMode: String? = null) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.toggleConnector(base, token, id, enabled, contextMode)
                accept(res)
                refreshConnectors()
            } catch (e: Exception) {
                showStatusHint(e.message ?: "切换连接设置失败")
            }
        }
    }

    fun updateRhythmPatch(patch: Map<String, Any>) {
        val jsonObj = buildJsonObject {
            for ((k, v) in patch) {
                when (v) {
                    is Boolean -> put(k, v)
                    is Number -> put(k, v)
                    else -> put(k, v.toString())
                }
            }
        }
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            try {
                val res = api.updateRhythm(base, token, jsonObj)
                accept(res)
            } catch (e: Exception) {
                showStatusHint(e.message ?: "更新节奏设置失败")
            }
        }
    }

    fun updateProactiveSettings(settings: DotProactiveSettings) {
        val base = _uiState.value.activeBaseUrl ?: return
        val token = _uiState.value.savedConnection?.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingProactiveSettings = true) }
            try {
                val res = api.updateProactiveSettings(base, token, settings)
                accept(res)
            } catch (e: Exception) {
                showStatusHint(e.message ?: "更新主动设置失败")
            } finally {
                _uiState.update { it.copy(isUpdatingProactiveSettings = false) }
            }
        }
    }

    fun triggerUndo() {
        val banner = _uiState.value.undoBanner ?: return
        undoDismissJob?.cancel()
        _uiState.update { it.copy(undoBanner = null) }
        viewModelScope.launch {
            if (banner.localUndoAction != null) {
                banner.localUndoAction.invoke()
                return@launch
            }
            val token = banner.undoToken ?: return@launch
            val base = _uiState.value.activeBaseUrl ?: return@launch
            val bearer = _uiState.value.savedConnection?.token ?: return@launch
            runCatching {
                accept(api.undo(base, bearer, token))
            }.onFailure { showStatusHint(it.message ?: "撤回失败") }
        }
    }

    fun cachedAttachmentBytes(previewUrl: String): ByteArray? = attachmentDataCache[previewUrl]

    suspend fun loadAttachmentBytes(attachment: DotChatAttachment): ByteArray? {
        attachmentDataCache[attachment.previewUrl]?.let { return it }
        if (!attachment.previewUrl.startsWith("/api/attachments/") ||
            attachment.previewUrl.startsWith("/api/attachments/local-")
        ) {
            return null
        }
        val base = _uiState.value.activeBaseUrl ?: return null
        val token = _uiState.value.savedConnection?.token ?: return null
        val bytes = runCatching { api.fetchAttachmentBytes(base, token, attachment.previewUrl) }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            if (attachmentDataCache.size >= 48) attachmentDataCache.clear()
            attachmentDataCache[attachment.previewUrl] = bytes
            _uiState.update { it.copy(attachmentCacheVersion = it.attachmentCacheVersion + 1) }
        }
        return bytes
    }

    fun attachmentAuthContext(attachment: DotChatAttachment): Pair<String, String>? {
        if (!attachment.previewUrl.startsWith("/api/attachments/") ||
            attachment.previewUrl.startsWith("/api/attachments/local-")
        ) {
            return null
        }
        val base = _uiState.value.activeBaseUrl ?: return null
        val token = _uiState.value.savedConnection?.token ?: return null
        val url = runCatching { api.attachmentEndpointUrl(base, attachment.previewUrl, download = false) }.getOrNull() ?: return null
        return url to token
    }

    fun cachedAttachmentFile(attachment: DotChatAttachment): java.io.File? {
        DotLocalPdfFactory.resolveLocalPdfFile(appContext.filesDir, attachment.previewUrl)?.let { return it }
        val dest = attachmentCacheFile(attachment)
        return if (dest.exists() && dest.isFile && dest.length() > 0L) dest else null
    }

    suspend fun downloadAttachmentFile(attachment: DotChatAttachment): java.io.File? {
        DotLocalPdfFactory.resolveLocalPdfFile(appContext.filesDir, attachment.previewUrl)?.let { return it }
        cachedAttachmentFile(attachment)?.let { return it }
        val dest = attachmentCacheFile(attachment)
        attachmentDataCache[attachment.previewUrl]?.takeIf { it.isNotEmpty() }?.let { cached ->
            dest.parentFile?.mkdirs()
            dest.writeBytes(cached)
            return dest
        }
        if (!attachment.previewUrl.startsWith("/api/attachments/") ||
            attachment.previewUrl.startsWith("/api/attachments/local-")
        ) {
            return null
        }
        val base = _uiState.value.activeBaseUrl ?: return null
        val token = _uiState.value.savedConnection?.token ?: return null
        return runCatching {
            api.downloadAttachmentToFile(base, token, attachment.previewUrl, dest)
        }.getOrNull()
    }

    private fun attachmentCacheFile(attachment: DotChatAttachment): java.io.File {
        val safeFolder = attachment.id
            .replace("/", "_")
            .replace("..", "_")
            .trim()
            .ifEmpty { "att" }
        val safeName = attachment.resolvedDisplayName
            .replace("/", "_")
            .replace("\\", "_")
            .trim()
            .ifEmpty { "attachment" }
        val dir = java.io.File(getApplication<Application>().cacheDir, "dot_attachments/$safeFolder")
        return java.io.File(dir, safeName)
    }

    private fun makeOptimisticAttachments(outgoing: List<DotOutgoingAttachment>, requestId: String): List<DotChatAttachment> =
        outgoing.mapIndexed { idx, att ->
            val localUrl = "/api/attachments/local-$requestId-$idx.jpg"
            runCatching {
                java.util.Base64.getDecoder().decode(att.dataBase64)
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { bytes ->
                if (attachmentDataCache.size >= 48) attachmentDataCache.clear()
                attachmentDataCache[localUrl] = bytes
            }
            DotChatAttachment(
                id = "local-att-$requestId-$idx",
                kind = att.kind,
                mimeType = att.mimeType,
                previewUrl = localUrl,
                width = att.width,
                height = att.height
            )
        }

    private fun accept(response: DotActionResponse) {
        if (!response.ok) {
            throw DotApiException.ServerError(response.error ?: response.reply ?: "电脑暂时无法完成这项操作")
        }
        response.snapshot?.let { applySnapshot(it) }
    }

    private fun applySnapshot(incoming: DotDashboardSnapshot) {
        val localMessages = storage.standaloneStore.loadState().messages
        val mergedIncoming = if (localMessages.isEmpty()) {
            incoming
        } else {
            incoming.copy(
                messages = DotStandaloneLocalStore.mergeMessages(incoming.messages, localMessages)
            )
        }
        storage.saveSnapshot(mergedIncoming)
        _uiState.update { s ->
            val syncedNav = s.navigationDossier?.let { nav ->
                mergedIncoming.dossiers.firstOrNull { it.id == nav.id } ?: nav
            }
            val syncedReader = s.readerDossier?.let { rd ->
                mergedIncoming.dossiers.firstOrNull { it.id == rd.id } ?: rd
            }
            val syncedMicroCard = s.selectedMicroCard?.let { mc ->
                mergedIncoming.microCards.firstOrNull { it.id == mc.id } ?: if (mergedIncoming.microCards.isEmpty()) mc else null
            }
            s.copy(
                snapshot = mergedIncoming,
                navigationDossier = syncedNav,
                readerDossier = syncedReader,
                selectedMicroCard = syncedMicroCard
            )
        }
        DotTodayAppWidgetProvider.updateAllWidgets(appContext)
    }

    private fun presentUndoBanner(
        message: String,
        undoToken: String? = null,
        localUndoAction: (suspend () -> Unit)? = null
    ) {
        undoDismissJob?.cancel()
        _uiState.update { it.copy(undoBanner = DotUndoBannerState(message, undoToken, localUndoAction)) }
        undoDismissJob = viewModelScope.launch {
            delay(8000)
            _uiState.update { it.copy(undoBanner = null) }
        }
    }

    fun showStatusHint(message: String) {
        statusDismissJob?.cancel()
        _uiState.update { it.copy(statusHint = message) }
        statusDismissJob = viewModelScope.launch {
            delay(5000)
            _uiState.update { it.copy(statusHint = null) }
        }
    }

    companion object {
        private fun proactiveShortTime(iso: String?): String {
            if (iso.isNullOrBlank()) return "刚刚"
            return runCatching {
                val inst = Instant.parse(iso)
                val zdt = inst.atZone(java.time.ZoneId.systemDefault())
                "%02d:%02d".format(zdt.hour, zdt.minute)
            }.getOrDefault("刚刚")
        }
    }
}
