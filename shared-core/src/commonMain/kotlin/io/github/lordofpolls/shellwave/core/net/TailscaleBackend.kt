package io.github.lordofpolls.shellwave.core.net

import kotlinx.coroutines.flow.StateFlow
import javax.net.SocketFactory

/**
 * Backend configuration (data-model.md §3): the auth key itself is never stored here —
 * only [authKeyPresent] — the secret lives sealed via `MasterKeyProvider`.
 */
data class TailscaleConfig(
    val enabled: Boolean = false,
    val hostname: String = "",
    val controlUrl: String = "",
    val authKeyPresent: Boolean = false,
)

/** Status snapshot mirroring `nodeStatusSnapshot` in tailscale-bridge (bridge.go). */
data class BackendTailscaleStatus(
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
) {
    val isRunning: Boolean
        get() = state.equals("Running", ignoreCase = true) && proxyPort > 0

    val needsLogin: Boolean
        get() = state.equals("NeedsLogin", ignoreCase = true)

    val isActive: Boolean
        get() = !state.equals("Stopped", ignoreCase = true)
}

/** One tailnet peer, mirroring `peerSnapshot` in tailscale-bridge (bridge.go). */
data class BackendTailscalePeer(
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
}

/** Ping result mirroring `pingResultSnapshot` in tailscale-bridge (bridge.go). */
data class BackendPingResult(
    val ip: String = "",
    val nodeName: String = "",
    val latencyMs: Double = 0.0,
    val direct: Boolean = false,
    val endpoint: String = "",
    val derpRegionCode: String = "",
    val derpRegionId: Int = 0,
    val peerRelay: String = "",
    val error: String? = null,
) {
    val isSuccess: Boolean
        get() = error.isNullOrBlank()
}

/** One active loopback TCP forward, mirroring `tcpForwardSnapshot` (forward.go). */
data class BackendForward(
    val localPort: Int,
    val targetHost: String,
    val targetPort: Int,
)

/** Loopback SOCKS5 proxy coordinates for tsnet dialing (always 127.0.0.1). */
data class SocksProxyCredentials(
    val host: String = "127.0.0.1",
    val port: Int,
    val username: String,
    val password: String,
)

/**
 * Embedded userspace Tailscale (contracts/platform-interfaces.md §7, T037): one lifecycle
 * (`start`/`stop`/`logout`) over live [status]/[peers]/[forwards] flows, peer ping
 * diagnostics, TCP forwards, and loopback-SOCKS5 credentials for SSH dialing.
 *
 * Implementations: `AndroidTailscaleBackend` (gomobile AAR, T038) and
 * `DesktopTailscaleBackend` (spawns `shellsurge-tsbridge`, T039). Backend-specific
 * locations (state dir, daemon binary/socket) are constructor parameters, not part of
 * this contract; [TailscaleConfig.authKeyPresent] tracks the sealed auth key.
 */
interface TailscaleBackend {
    val status: StateFlow<BackendTailscaleStatus>
    val peers: StateFlow<List<BackendTailscalePeer>>
    val forwards: StateFlow<List<BackendForward>>

    /**
     * Starts the node. [authKey] wins when non-null; otherwise the implementation falls
     * back to its sealed stored key (if any). Interactive browser login is used when no
     * auth key is available ([BackendTailscaleStatus.authUrl] surfaces the URL).
     */
    suspend fun start(config: TailscaleConfig, authKey: String? = null): Result<Unit>

    suspend fun stop()

    suspend fun logout()

    suspend fun pingPeer(target: String): BackendPingResult

    /** Starts a loopback TCP forward; returns the bound local port. */
    suspend fun startTcpForward(targetHost: String, targetPort: Int): Result<Int>

    suspend fun stopTcpForward(localPort: Int)

    /** Current SOCKS5 credentials, or null while the proxy is not running. */
    suspend fun socksProxyCredentials(): SocksProxyCredentials?

    /** Latest cached [socksProxyCredentials] as a dialing [SocketFactory], if running now. */
    fun socketFactory(): SocketFactory?
}
