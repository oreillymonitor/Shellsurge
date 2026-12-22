package io.github.lordofpolls.shellwave.core.net

import io.github.lordofpolls.shellwave.core.crypto.AndroidMasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.core.net.BackendForward
import io.github.lordofpolls.shellwave.core.net.BackendPingResult
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.BackendTailscaleStatus
import io.github.lordofpolls.shellwave.core.net.SocksProxyCredentials
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Base64
import javax.net.SocketFactory

/**
 * Android [TailscaleBackend] (T038): adapts the existing gomobile-backed
 * [TailscaleManager] to the shared contract so Android and desktop sessions sit behind
 * one interface. The manager keeps owning node lifecycle, network snapshots and
 * polling; this adapter maps its flows/models and persists the auth key sealed via
 * [AndroidMasterKeyProvider] (Keystore) instead of re-typing it per launch.
 */
class AndroidTailscaleBackend(
    private val manager: TailscaleManager,
    private val store: KeyValueStore,
    private val masterKey: MasterKeyProvider = AndroidMasterKeyProvider(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : TailscaleBackend {

    override val status: StateFlow<BackendTailscaleStatus> =
        manager.status.map { it.toBackend() }.stateIn(scope, SharingStarted.Eagerly, BackendTailscaleStatus())

    override val peers: StateFlow<List<BackendTailscalePeer>> =
        manager.peers.map { list -> list.map { it.toBackend() } }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val forwards: StateFlow<List<BackendForward>> =
        manager.webForwards.map { list ->
            list.map { BackendForward(it.localPort, it.targetHost, it.targetPort) }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override suspend fun start(config: TailscaleConfig, authKey: String?): Result<Unit> {
        if (config.hostname.isNotBlank()) {
            TailscalePreferences.setHostname(store, config.hostname.trim())
        }
        if (config.controlUrl.isNotBlank()) {
            TailscalePreferences.setControlUrl(store, config.controlUrl.trim())
        }
        val supplied = authKey?.takeIf { it.isNotBlank() }
        if (supplied != null) sealAuthKey(supplied)
        val effective = supplied ?: loadSealedAuthKey() ?: ""
        return manager.start(effective)
    }

    override suspend fun stop() = manager.stop()

    override suspend fun logout() = manager.logout()

    override suspend fun pingPeer(target: String): BackendPingResult {
        val r = manager.pingPeer(target)
        return BackendPingResult(
            ip = r.ip,
            nodeName = r.nodeName,
            latencyMs = r.latencyMs,
            direct = r.direct,
            endpoint = r.endpoint,
            derpRegionCode = r.derpRegionCode,
            derpRegionId = r.derpRegionId,
            peerRelay = r.peerRelay,
            error = r.error,
        )
    }

    override suspend fun startTcpForward(targetHost: String, targetPort: Int): Result<Int> =
        manager.startWebForward(targetHost, targetPort)

    override suspend fun stopTcpForward(localPort: Int) = manager.stopWebForward(localPort)

    override suspend fun socksProxyCredentials(): SocksProxyCredentials? =
        manager.proxyCredentials()

    override fun socketFactory(): SocketFactory? = manager.socketFactory()

    // --- sealed auth key (prefs holds only the sealed blob, never the key) ----------

    private suspend fun sealAuthKey(authKey: String) {
        runCatching {
            val box = masterKey.seal(AUTH_KEY_ALIAS, authKey.toByteArray(Charsets.UTF_8))
            val encoded = Base64.getEncoder().encodeToString(box.iv + box.ciphertext)
            store.putString(KEY_AUTH_KEY_SEALED, encoded)
            store.putBoolean(KEY_AUTH_KEY_PRESENT, true)
        }
    }

    private suspend fun loadSealedAuthKey(): String? {
        val encoded = store.getString(KEY_AUTH_KEY_SEALED, null) ?: return null
        return runCatching {
            val raw = Base64.getDecoder().decode(encoded)
            require(raw.size > IV_BYTES)
            val box = SealedBox(
                iv = raw.copyOfRange(0, IV_BYTES),
                ciphertext = raw.copyOfRange(IV_BYTES, raw.size),
            )
            masterKey.unseal(AUTH_KEY_ALIAS, box).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private fun TailscaleStatus.toBackend() = BackendTailscaleStatus(
        state = state,
        authUrl = authUrl,
        selfHostname = selfHostname,
        selfIp = selfIp,
        tailnetName = tailnetName,
        magicDnsSuffix = magicDnsSuffix,
        proxyPort = proxyPort,
        peersVersion = peersVersion,
        lastError = lastError,
        detail = detail,
    )

    private fun TailscalePeer.toBackend() = BackendTailscalePeer(
        id = id,
        hostName = hostName,
        dnsName = dnsName,
        ips = ips,
        os = os,
        online = online,
        sshHostKeys = sshHostKeys,
        primaryRoutes = primaryRoutes,
        curAddr = curAddr,
        relay = relay,
        active = active,
    )

    private companion object {
        const val AUTH_KEY_ALIAS = "tailscale_auth_key"
        const val IV_BYTES = 12
        const val KEY_AUTH_KEY_SEALED = "tailscale.authKeySealed"
        const val KEY_AUTH_KEY_PRESENT = "tailscale.authKeyPresent"
    }
}
