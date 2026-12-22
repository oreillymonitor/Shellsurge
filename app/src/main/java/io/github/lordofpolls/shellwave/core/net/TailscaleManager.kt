package io.github.lordofpolls.shellwave.core.net

import io.github.lordofpolls.shellwave.platform.keyValueStore

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale
import javax.net.SocketFactory

private const val TAG = "TailscaleManager"
private const val STATUS_POLL_CONNECTING_MS = 400L
private const val STATUS_POLL_INTERVAL_MS = 1_500L

data class TailscaleStatus(
    val state: String = "Stopped",
    val authUrl: String? = null,
    val selfHostname: String? = null,
    val selfIp: String? = null,
    val tailnetName: String? = null,
    val magicDnsSuffix: String? = null,
    val proxyPort: Int = 0,
    val peersVersion: Long = 0L,
    val lastError: String? = null,
    val detail: String? = null,
    val libraryAvailable: Boolean = true,
) {
    val isRunning: Boolean
        get() = state.equals("Running", ignoreCase = true) && proxyPort > 0

    val needsLogin: Boolean
        get() = state.equals("NeedsLogin", ignoreCase = true)

    val isActive: Boolean
        get() = !state.equals("Stopped", ignoreCase = true)
}

data class TailscalePeer(
    val id: String,
    val hostName: String,
    val dnsName: String,
    val ips: List<String>,
    val os: String,
    val online: Boolean,
    val sshHostKeys: Boolean,
    val primaryRoutes: List<String> = emptyList(),
    val curAddr: String = "",
    val relay: String = "",
    val active: Boolean = false,
) {
    val primaryAddress: String
        get() = dnsName.removeSuffix(".").ifBlank {
            ips.firstOrNull { !it.contains(':') }.orEmpty().ifBlank {
                ips.firstOrNull().orEmpty().ifBlank { hostName }
            }
        }

    val watchKey: String
        get() = id.ifBlank { primaryAddress.lowercase(Locale.ROOT) }

    val pathBadge: Pair<String, Boolean>?
        get() = formatPeerPathBadge(curAddr, relay)
}

internal interface TailscaleNodeClient {
    fun start(stateDir: String, hostname: String, authKey: String, controlUrl: String)
    fun stop()
    fun logout()
    fun notifyNetworkChanged()
    fun updateNetwork(defaultIface: String, gatewayIp: String, interfacesJson: String) {}
    fun proxyPort(): Int
    fun proxyUsername(): String
    fun proxyPassword(): String
    fun statusJson(): String
    fun peersJson(): String
    fun pingPeerJson(target: String): String = """{"error":"Ping unavailable in this build"}"""
    fun startTcpForward(targetHost: String, targetPort: Int): Int =
        throw UnsupportedOperationException("TCP forward unavailable in this build")
    fun stopTcpForward(localPort: Int) {}
    fun stopAllTcpForwards() {}
    fun activeTcpForwardsJson(): String = "[]"
}

internal class GomobileTailscaleNodeClient private constructor(
    private val nodeInstance: Any,
) : TailscaleNodeClient {

    private val cls = nodeInstance.javaClass

    override fun start(stateDir: String, hostname: String, authKey: String, controlUrl: String) {
        invokeUnwrapped(
            "start",
            arrayOf(String::class.java, String::class.java, String::class.java, String::class.java),
            stateDir,
            hostname,
            authKey,
            controlUrl,
        )
    }

    override fun stop() {
        invokeUnwrapped("stop", emptyArray())
    }

    override fun logout() {
        invokeUnwrapped("logout", emptyArray())
    }

    override fun notifyNetworkChanged() {
        runCatching { invokeUnwrapped("notifyNetworkChanged", emptyArray()) }
    }

    override fun updateNetwork(defaultIface: String, gatewayIp: String, interfacesJson: String) {
        runCatching {
            invokeUnwrapped(
                "updateNetwork",
                arrayOf(String::class.java, String::class.java, String::class.java),
                defaultIface,
                gatewayIp,
                interfacesJson,
            )
        }
    }

    override fun proxyPort(): Int =
        (invokeUnwrapped("proxyPort", emptyArray()) as? Number)?.toInt() ?: 0

    override fun proxyUsername(): String =
        invokeUnwrapped("proxyUsername", emptyArray()) as? String ?: ""

    override fun proxyPassword(): String =
        invokeUnwrapped("proxyPassword", emptyArray()) as? String ?: ""

    override fun statusJson(): String =
        invokeAnyName(listOf("statusJSON", "statusJson")) as? String ?: "{}"

    override fun peersJson(): String =
        invokeAnyName(listOf("peersJSON", "peersJson")) as? String ?: "[]"

    override fun pingPeerJson(target: String): String =
        invokeAnyNameWithArgs(
            names = listOf("pingPeerJSON", "pingPeerJson"),
            paramTypes = arrayOf(String::class.java),
            target,
        ) as? String ?: """{"error":"Ping unavailable in this build"}"""

    override fun startTcpForward(targetHost: String, targetPort: Int): Int {
        val result = invokeAnyNameWithArgs(
            names = listOf("startTCPForward", "startTcpForward"),
            paramTypes = arrayOf(String::class.java, Int::class.javaPrimitiveType!!),
            targetHost,
            targetPort,
        ) ?: error("TCP forward unavailable in this build")
        return (result as Number).toInt()
    }

    override fun stopTcpForward(localPort: Int) {
        runCatching {
            invokeAnyNameWithArgs(
                names = listOf("stopTCPForward", "stopTcpForward"),
                paramTypes = arrayOf(Int::class.javaPrimitiveType!!),
                localPort,
            )
        }
    }

    override fun stopAllTcpForwards() {
        runCatching {
            invokeAnyName(listOf("stopAllTCPForwards", "stopAllTcpForwards"))
        }
    }

    override fun activeTcpForwardsJson(): String =
        runCatching {
            invokeAnyName(listOf("activeTCPForwardsJSON", "activeTcpForwardsJson")) as? String
        }.getOrNull() ?: "[]"

    private fun invokeAnyName(names: List<String>): Any? =
        invokeAnyNameWithArgs(names, emptyArray())

    private fun invokeAnyNameWithArgs(
        names: List<String>,
        paramTypes: Array<Class<*>>,
        vararg args: Any?,
    ): Any? {
        for (name in names) {
            val method = runCatching { cls.getMethod(name, *paramTypes) }.getOrNull() ?: continue
            return try {
                method.invoke(nodeInstance, *args)
            } catch (e: InvocationTargetException) {
                throw (e.targetException ?: e)
            }
        }
        return null
    }

    private fun invokeUnwrapped(name: String, paramTypes: Array<Class<*>>, vararg args: Any?): Any? {
        val method = cls.getMethod(name, *paramTypes)
        return try {
            method.invoke(nodeInstance, *args)
        } catch (e: InvocationTargetException) {
            throw (e.targetException ?: e)
        }
    }

    companion object {
        private const val BRIDGE_CLASS = "io.github.lordofpolls.shellwave.tailscale.tsbridge.Tsbridge"

        fun tryCreate(context: Context): Result<TailscaleNodeClient> =
            runCatching {
                TailscaleCrashDiagnostics.recordStage(context, "1:load_library_gojni")
                System.loadLibrary("gojni")

                TailscaleCrashDiagnostics.recordStage(context, "2:seq_init")
                val seqClass = Class.forName("go.Seq")

                TailscaleCrashDiagnostics.recordStage(context, "3:seq_set_context")
                runCatching {
                    seqClass.getMethod("setContext", Context::class.java)
                        .invoke(null, context.applicationContext)
                }

                TailscaleCrashDiagnostics.recordStage(context, "4:tsbridge_init")
                val bridgeClass = Class.forName(BRIDGE_CLASS)

                TailscaleCrashDiagnostics.recordStage(context, "5:new_node")
                val newNode = bridgeClass.getMethod("newNode")
                val node = newNode.invoke(null)
                    ?: error("Tsbridge.newNode() returned null")
                GomobileTailscaleNodeClient(node)
            }.onFailure { e ->
                Log.e(TAG, "Failed to initialize embedded Tailscale node", e)
            }

        fun tryCreate(): TailscaleNodeClient? =
            try {
                val bridgeClass = Class.forName(BRIDGE_CLASS)
                val newNode = bridgeClass.getMethod("newNode")
                val node = newNode.invoke(null) ?: return null
                GomobileTailscaleNodeClient(node)
            } catch (e: Throwable) {
                Log.w(TAG, "Embedded Tailscale native library not present: ${e.message}")
                null
            }
    }
}

internal fun parseTailscaleStatusJson(raw: String): TailscaleStatus {
    return runCatching {
        val obj = JSONObject(raw)
        TailscaleStatus(
            state = obj.optString("state", "Stopped").ifBlank { "Stopped" },
            authUrl = obj.optString("authUrl", "").trim().takeIf { it.isNotEmpty() },
            selfHostname = obj.optString("selfHostname", "").trim().takeIf { it.isNotEmpty() },
            selfIp = obj.optString("selfIp", "").trim().takeIf { it.isNotEmpty() },
            tailnetName = obj.optString("tailnetName", "").trim().takeIf { it.isNotEmpty() },
            magicDnsSuffix = obj.optString("magicDnsSuffix", "").trim().takeIf { it.isNotEmpty() },
            proxyPort = obj.optInt("proxyPort", 0),
            peersVersion = obj.optLong("peersVersion", 0L),
            lastError = obj.optString("lastError", "").trim().takeIf { it.isNotEmpty() },
            detail = obj.optString("detail", "").trim().takeIf { it.isNotEmpty() },
            libraryAvailable = true,
        )
    }.getOrElse {
        TailscaleStatus(state = "Stopped", lastError = it.message, libraryAvailable = true)
    }
}

internal fun parseTailscalePeersJson(raw: String): List<TailscalePeer> {
    return runCatching {
        val array = JSONArray(raw)
        val result = ArrayList<TailscalePeer>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val ipsArray = obj.optJSONArray("ips")
            val ips = mutableListOf<String>()
            if (ipsArray != null) {
                for (j in 0 until ipsArray.length()) {
                    ipsArray.optString(j, "").trim().takeIf { it.isNotEmpty() }?.let { ips += it }
                }
            }
            val routesArray = obj.optJSONArray("primaryRoutes")
            val primaryRoutes = mutableListOf<String>()
            if (routesArray != null) {
                for (j in 0 until routesArray.length()) {
                    routesArray.optString(j, "").trim().takeIf { it.isNotEmpty() }?.let { primaryRoutes += it }
                }
            }
            result += TailscalePeer(
                id = obj.optString("id", ""),
                hostName = obj.optString("hostName", ""),
                dnsName = obj.optString("dnsName", ""),
                ips = ips,
                os = obj.optString("os", ""),
                online = obj.optBoolean("online", false),
                sshHostKeys = obj.optBoolean("sshHostKeys", false),
                primaryRoutes = primaryRoutes,
                curAddr = obj.optString("curAddr", "").trim(),
                relay = obj.optString("relay", "").trim(),
                active = obj.optBoolean("active", false),
            )
        }
        result
    }.getOrDefault(emptyList())
}

/**
 * Manages the embedded userspace Tailscale (`tsnet`) lifecycle, interactive OAuth/AuthKey state,
 * MagicDNS loopback [SocketFactory], and live Tailnet peer directory without Android `VpnService`.
 */
open class TailscaleManager
constructor(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @VisibleForTesting
    internal var nodeFactory: () -> TailscaleNodeClient? = {
        val result = GomobileTailscaleNodeClient.tryCreate(context)
        lastNodeCreateError = result.exceptionOrNull()?.let { "${it::class.java.simpleName}: ${it.message}" }
        result.getOrNull()
    }

    @Volatile
    private var lastNodeCreateError: String? = null

    @Volatile
    private var activeNode: TailscaleNodeClient? = null
    private var pollJob: Job? = null
    private var lastLoadedRunningPeers = false
    private var lastPeersVersion = -1L
    private val forwardTimeoutJobs = mutableMapOf<Int, Job>()

    private val _status = MutableStateFlow(TailscaleStatus())
    open val status: StateFlow<TailscaleStatus> = _status.asStateFlow()

    private val _peers = MutableStateFlow<List<TailscalePeer>>(emptyList())
    open val peers: StateFlow<List<TailscalePeer>> = _peers.asStateFlow()

    private val _webForwards = MutableStateFlow<List<TailscaleWebForward>>(emptyList())
    open val webForwards: StateFlow<List<TailscaleWebForward>> = _webForwards.asStateFlow()

    private val _watchedPeers = MutableStateFlow<Map<String, WatchedPeerState>>(emptyMap())
    open val watchedPeers: StateFlow<Map<String, WatchedPeerState>> = _watchedPeers.asStateFlow()

    private val _peerCameOnlineEvents = MutableSharedFlow<WatchedPeerOnlineEvent>(extraBufferCapacity = 8)
    open val peerCameOnlineEvents: SharedFlow<WatchedPeerOnlineEvent> = _peerCameOnlineEvents.asSharedFlow()

    private fun stateDir(): File = File(context.filesDir, "tsnet")

    open suspend fun start(authKey: String = ""): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (activeNode != null && _status.value.isRunning) {
                return@withContext Result.success(Unit)
            }
            val node = activeNode ?: nodeFactory() ?: run {
                val errMsg = lastNodeCreateError
                    ?: "Embedded Tailscale library is not bundled in this build."
                val unavailable = TailscaleStatus(
                    state = "Unavailable",
                    lastError = errMsg,
                    libraryAvailable = lastNodeCreateError != null,
                )
                _status.value = unavailable
                return@withContext Result.failure(IllegalStateException(errMsg))
            }

            return@withContext runCatching {
                TailscalePreferences.setEnabled(context.keyValueStore(), true)
                _status.value = _status.value.copy(
                    state = "Starting",
                    lastError = null,
                    detail = null,
                    libraryAvailable = true,
                )
                TailscaleCrashDiagnostics.recordStage(context, "6:collect_and_update_network")
                pushNetworkSnapshot(node)
                val hostname = TailscalePreferences.getHostname(context.keyValueStore())
                val controlUrl = TailscalePreferences.getControlUrl(context.keyValueStore())
                TailscaleCrashDiagnostics.recordStage(context, "7:node_start")
                node.start(stateDir().absolutePath, hostname, authKey.trim(), controlUrl)
                activeNode = node
                lastLoadedRunningPeers = false
                lastPeersVersion = -1L
                TailscaleCrashDiagnostics.recordStage(context, "8:sync_snapshot")
                syncSnapshot(node)
                startPolling(node)
                TailscaleCrashDiagnostics.recordStage(context, "9:polling_started")
            }.onFailure { err ->
                TailscaleCrashDiagnostics.recordStage(context, "start_failed:${err::class.java.simpleName}")
                _status.value = _status.value.copy(
                    state = "Stopped",
                    lastError = err.message ?: "Failed to start Tailscale node",
                )
            }
        }
    }

    open suspend fun stop() = withContext(Dispatchers.IO) {
        mutex.withLock {
            pollJob?.cancel()
            pollJob = null
            lastLoadedRunningPeers = false
            lastPeersVersion = -1L
            clearForwardsAndWatchesLocked(activeNode)
            runCatching { activeNode?.stop() }
            activeNode = null
            _peers.value = emptyList()
            _status.value = TailscaleStatus(state = "Stopped", libraryAvailable = _status.value.libraryAvailable)
        }
    }

    open suspend fun logout() = withContext(Dispatchers.IO) {
        mutex.withLock {
            pollJob?.cancel()
            pollJob = null
            lastLoadedRunningPeers = false
            lastPeersVersion = -1L
            clearForwardsAndWatchesLocked(activeNode)
            runCatching { activeNode?.logout() }
            activeNode = null
            runCatching { stateDir().deleteRecursively() }
            TailscalePreferences.setEnabled(context.keyValueStore(), false)
            _peers.value = emptyList()
            _status.value = TailscaleStatus(state = "Stopped", libraryAvailable = _status.value.libraryAvailable)
        }
    }

    open suspend fun refreshPeers() = withContext(Dispatchers.IO) {
        val node = activeNode ?: return@withContext
        val raw = runCatching { node.peersJson() }.getOrNull() ?: return@withContext
        val parsed = parseTailscalePeersJson(raw)
        _peers.value = parsed
        evaluateWatchedPeers(parsed)
    }

    open suspend fun ensureRunning(timeoutMs: Long = 20_000L): Result<SocketFactory> =
        withContext(Dispatchers.IO) {
            socketFactory()?.let { return@withContext Result.success(it) }

            val startResult = start()
            if (startResult.isFailure) {
                return@withContext Result.failure(startResult.exceptionOrNull()!!)
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                activeNode?.let { syncSnapshot(it) }
                socketFactory()?.let { return@withContext Result.success(it) }
                val current = _status.value
                if (current.needsLogin) {
                    return@withContext Result.failure(
                        IllegalStateException("Tailscale sign-in required — open Settings → Tailscale to sign in."),
                    )
                }
                delay(250L)
            }
            val lastErr = _status.value.lastError
            Result.failure(
                IllegalStateException(
                    lastErr ?: "Timed out waiting for embedded Tailscale node (${_status.value.state}).",
                ),
            )
        }

    open fun isRunning(): Boolean = _status.value.isRunning

    open fun matchesKnownPeer(hostname: String): Boolean {
        val clean = hostname.trim().lowercase().removeSuffix(".")
        if (clean.isEmpty()) return false
        return _peers.value.any { peer ->
            val dns = peer.dnsName.trim().lowercase().removeSuffix(".")
            val shortDns = dns.substringBefore('.')
            peer.hostName.trim().lowercase() == clean ||
                (dns.isNotEmpty() && dns == clean) ||
                (shortDns.isNotEmpty() && shortDns == clean)
        }
    }

    open fun matchesSubnetRoute(hostname: String): Boolean =
        findMatchingSubnetPeer(hostname, _peers.value) != null

    open fun findPeerForHost(hostname: String): TailscalePeer? {
        val clean = hostname.trim().lowercase().removeSuffix(".").removePrefix("[").removeSuffix("]")
        if (clean.isEmpty()) return null
        _peers.value.firstOrNull { peer ->
            val dns = peer.dnsName.trim().lowercase().removeSuffix(".")
            val shortDns = dns.substringBefore('.')
            peer.hostName.trim().lowercase() == clean ||
                (dns.isNotEmpty() && dns == clean) ||
                (shortDns.isNotEmpty() && shortDns == clean) ||
                peer.ips.any { it.equals(clean, ignoreCase = true) }
        }?.let { return it }
        return findMatchingSubnetPeer(clean, _peers.value)?.first
    }

    open fun isTailscaleRoutableHost(hostname: String): Boolean {
        if (TailscalePreferences.looksLikeTailscaleHost(hostname) || matchesKnownPeer(hostname)) {
            return true
        }
        return TailscalePreferences.isAutoRouteSubnetsEnabled(context.keyValueStore()) && matchesSubnetRoute(hostname)
    }

    open fun advertisedSubnets(): List<Pair<String, TailscalePeer>> {
        val seen = LinkedHashMap<String, TailscalePeer>()
        for (peer in _peers.value) {
            if (!peer.online) continue
            for (route in peer.primaryRoutes) {
                seen.putIfAbsent(route, peer)
            }
        }
        return seen.entries.map { it.key to it.value }
    }

    open suspend fun pingPeer(target: String): TailscalePingResult = withContext(Dispatchers.IO) {
        val node = activeNode
            ?: return@withContext TailscalePingResult(error = "Embedded Tailscale is not running")
        val raw = runCatching { node.pingPeerJson(target) }
            .getOrElse { err ->
                return@withContext TailscalePingResult(error = err.message ?: "Ping failed")
            }
        parseTailscalePingJson(raw)
    }

    open suspend fun startWebForward(
        targetHost: String,
        targetPort: Int,
        autoStopAfterMs: Long = 60 * 60 * 1000L,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val node = activeNode
            ?: return@withContext Result.failure(IllegalStateException("Embedded Tailscale is not running"))
        runCatching {
            val localPort = node.startTcpForward(targetHost, targetPort)
            refreshWebForwards(node)
            forwardTimeoutJobs.remove(localPort)?.cancel()
            if (autoStopAfterMs > 0L) {
                forwardTimeoutJobs[localPort] = scope.launch {
                    delay(autoStopAfterMs)
                    stopWebForward(localPort)
                }
            }
            localPort
        }
    }

    open suspend fun stopWebForward(localPort: Int) {
        withContext(Dispatchers.IO) {
            forwardTimeoutJobs.remove(localPort)?.cancel()
            val node = activeNode ?: return@withContext
            runCatching { node.stopTcpForward(localPort) }
            refreshWebForwards(node)
        }
    }

    open fun watchPeerUntilOnline(peer: TailscalePeer, reconnectSessionId: Long? = null) {
        val key = peer.watchKey
        val label = peer.hostName.ifBlank { peer.primaryAddress }
        _watchedPeers.value = _watchedPeers.value + (
            key to WatchedPeerState(
                watchKey = key,
                label = label,
                peerHostname = peer.primaryAddress,
                reconnectSessionId = reconnectSessionId,
                waitForOfflineFirst = peer.online,
            )
        )
    }

    open fun cancelPeerWatch(watchKey: String) {
        if (_watchedPeers.value.containsKey(watchKey)) {
            _watchedPeers.value = _watchedPeers.value - watchKey
        }
    }

    private fun refreshWebForwards(node: TailscaleNodeClient) {
        val raw = runCatching { node.activeTcpForwardsJson() }.getOrDefault("[]")
        _webForwards.value = parseActiveTcpForwardsJson(raw)
    }

    private fun clearForwardsAndWatchesLocked(node: TailscaleNodeClient?) {
        forwardTimeoutJobs.values.forEach { it.cancel() }
        forwardTimeoutJobs.clear()
        runCatching { node?.stopAllTcpForwards() }
        _webForwards.value = emptyList()
        _watchedPeers.value = emptyMap()
    }

    private fun evaluateWatchedPeers(peersList: List<TailscalePeer>) {
        val currentWatches = _watchedPeers.value
        if (currentWatches.isEmpty()) return

        var updated: MutableMap<String, WatchedPeerState>? = null
        for ((key, watch) in currentWatches) {
            val matched = peersList.firstOrNull { peer ->
                peer.watchKey == key ||
                    peer.hostName.equals(watch.peerHostname, ignoreCase = true) ||
                    peer.primaryAddress.equals(watch.peerHostname, ignoreCase = true)
            } ?: continue

            if (watch.waitForOfflineFirst) {
                if (!matched.online) {
                    val map = updated ?: currentWatches.toMutableMap().also { updated = it }
                    map[key] = watch.copy(waitForOfflineFirst = false)
                }
            } else if (matched.online) {
                val map = updated ?: currentWatches.toMutableMap().also { updated = it }
                map.remove(key)
                _peerCameOnlineEvents.tryEmit(
                    WatchedPeerOnlineEvent(peer = matched, reconnectSessionId = watch.reconnectSessionId),
                )
            }
        }
        updated?.let { _watchedPeers.value = it }
    }

    /** Loopback SOCKS5 coordinates for the shared backend contract (T038); null while down. */
    open fun proxyCredentials(): SocksProxyCredentials? {
        val node = activeNode ?: return null
        val snap = _status.value
        if (!snap.isRunning) return null
        val port = runCatching { node.proxyPort() }.getOrDefault(0).takeIf { it > 0 } ?: snap.proxyPort
        val user = runCatching { node.proxyUsername() }.getOrDefault("")
        val pass = runCatching { node.proxyPassword() }.getOrDefault("")
        if (port <= 0 || user.isEmpty() || pass.isEmpty()) return null
        return SocksProxyCredentials(port = port, username = user, password = pass)
    }

    open fun socketFactory(): SocketFactory? {
        val node = activeNode ?: return null
        val snap = _status.value
        if (!snap.isRunning) return null
        val port = runCatching { node.proxyPort() }.getOrDefault(0).takeIf { it > 0 } ?: snap.proxyPort
        val user = runCatching { node.proxyUsername() }.getOrDefault("")
        val pass = runCatching { node.proxyPassword() }.getOrDefault("")
        if (port <= 0 || user.isEmpty() || pass.isEmpty()) return null
        return TailscaleSocketFactory(proxyPort = port, username = user, password = pass)
    }

    open fun notifyNetworkChanged() {
        val node = activeNode ?: return
        pushNetworkSnapshot(node)
        node.notifyNetworkChanged()
    }

    private fun pushNetworkSnapshot(node: TailscaleNodeClient) {
        val snap = collectAndroidNetworkSnapshot(context)
        runCatching {
            node.updateNetwork(snap.defaultIface, snap.gatewayIp, snap.interfacesJson)
        }
    }

    private fun startPolling(node: TailscaleNodeClient) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && activeNode === node) {
                val snap = syncSnapshot(node)
                if (snap.isRunning && (!lastLoadedRunningPeers || snap.peersVersion != lastPeersVersion)) {
                    lastLoadedRunningPeers = true
                    lastPeersVersion = snap.peersVersion
                    refreshPeers()
                }
                delay(if (snap.isRunning) STATUS_POLL_INTERVAL_MS else STATUS_POLL_CONNECTING_MS)
            }
        }
    }

    private fun syncSnapshot(node: TailscaleNodeClient): TailscaleStatus {
        val raw = runCatching { node.statusJson() }.getOrNull() ?: return _status.value
        val parsed = parseTailscaleStatusJson(raw)
        _status.value = parsed
        return parsed
    }
}

internal data class AndroidNetworkSnapshot(
    val defaultIface: String,
    val gatewayIp: String,
    val interfacesJson: String,
)

internal fun collectAndroidNetworkSnapshot(context: Context): AndroidNetworkSnapshot {
    var defaultIface = ""
    var gatewayIp = ""
    runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val lp = activeNet?.let { cm.getLinkProperties(it) }
        if (lp != null) {
            defaultIface = lp.interfaceName?.trim().orEmpty()
            val defaultRouteGw = lp.routes
                .firstOrNull { it.isDefaultRoute && it.gateway != null && !it.gateway!!.isAnyLocalAddress }
                ?.gateway
                ?: lp.routes
                    .filter { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }
                    .mapNotNull { it.gateway }
                    .firstOrNull()
            gatewayIp = defaultRouteGw?.hostAddress?.substringBefore('%')?.trim().orEmpty()
        }
    }

    val ifacesJson = runCatching {
        val arr = JSONArray()
        val enumIfaces = NetworkInterface.getNetworkInterfaces()
        if (enumIfaces != null) {
            for (nif in enumIfaces) {
                val up = runCatching { nif.isUp }.getOrDefault(false)
                val loopback = runCatching { nif.isLoopback }.getOrDefault(false)
                val p2p = runCatching { nif.isPointToPoint }.getOrDefault(false)
                val multicast = runCatching { nif.supportsMulticast() }.getOrDefault(false)
                val mtu = runCatching { nif.mtu }.getOrDefault(1500)
                val addrsJson = JSONArray()
                runCatching {
                    for (ifa in nif.interfaceAddresses) {
                        val host = ifa.address?.hostAddress?.substringBefore('%')?.trim().orEmpty()
                        val prefix = ifa.networkPrefixLength.toInt()
                        if (host.isNotEmpty() && prefix > 0) {
                            addrsJson.put("$host/$prefix")
                        }
                    }
                }
                if (addrsJson.length() == 0 && !up) continue
                val obj = JSONObject()
                obj.put("name", nif.name ?: continue)
                obj.put("index", nif.index)
                obj.put("mtu", mtu)
                obj.put("up", up)
                obj.put("loopback", loopback)
                obj.put("pointToPoint", p2p)
                obj.put("broadcast", !p2p && !loopback)
                obj.put("multicast", multicast)
                obj.put("addrs", addrsJson)
                arr.put(obj)
            }
        }
        arr.toString()
    }.getOrDefault("[]")

    return AndroidNetworkSnapshot(
        defaultIface = defaultIface,
        gatewayIp = gatewayIp,
        interfacesJson = ifacesJson,
    )
}
