package ai.finvo.dot.mobile.system

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.util.concurrent.Executors

data class DotDiscoveredComputer(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val fingerprint: String?
)

class DotNsdDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val _discovered = MutableStateFlow<List<DotDiscoveredComputer>>(emptyList())
    val discovered: StateFlow<List<DotDiscoveredComputer>> = _discovered.asStateFlow()

    private val resolveExecutor = Executors.newSingleThreadExecutor()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val foundMap = LinkedHashMap<String, DotDiscoveredComputer>()

    private fun acquireMulticastLock() {
        runCatching {
            val lock = multicastLock ?: wifiManager?.createMulticastLock("dsh-dot-mdns")?.apply {
                setReferenceCounted(false)
            }
            if (lock != null) {
                multicastLock = lock
                if (!lock.isHeld) {
                    lock.acquire()
                }
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        }
    }

    fun startSearching() {
        val manager = nsdManager ?: return
        if (discoveryListener != null) return
        acquireMulticastLock()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {
                releaseMulticastLock()
            }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopSearching()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
                releaseMulticastLock()
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(foundMap) {
                    foundMap.remove(serviceInfo.serviceName)
                    _discovered.value = foundMap.values.toList()
                }
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                resolveService(manager, serviceInfo)
            }
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices("_dotmobile._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            discoveryListener = null
            releaseMulticastLock()
        }
    }

    fun stopSearching() {
        val manager = nsdManager ?: return
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        releaseMulticastLock()
    }

    @Suppress("DEPRECATION")
    private fun resolveService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                manager.registerServiceInfoCallback(
                    serviceInfo,
                    resolveExecutor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            recordResolved(info)
                            runCatching { manager.unregisterServiceInfoCallback(this) }
                        }
                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                    }
                )
            }
        } else {
            runCatching {
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        recordResolved(info)
                    }
                })
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recordResolved(info: NsdServiceInfo) {
        val attrs = info.attributes
        val lanFromTxt = attrs["lan"]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
        val fp = attrs["fp"]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
        val hostLabel = attrs["host"]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
            ?: info.serviceName.removePrefix("Dot · ").trim().ifEmpty { info.serviceName }

        val hostAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                ?: info.hostAddresses.firstOrNull()?.hostAddress
        } else {
            info.host?.hostAddress
        }
        val port = info.port.takeIf { it > 0 } ?: 58471
        val baseUrl = lanFromTxt ?: hostAddr?.let {
            val formatted = if (it.contains(":")) "[$it]" else it
            "http://$formatted:$port"
        } ?: return

        val entry = DotDiscoveredComputer(
            id = info.serviceName,
            displayName = hostLabel,
            baseUrl = baseUrl,
            fingerprint = fp
        )
        synchronized(foundMap) {
            foundMap[info.serviceName] = entry
            _discovered.value = foundMap.values.toList()
        }
    }
}
