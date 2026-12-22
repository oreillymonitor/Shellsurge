package io.github.lordofpolls.shellwave.ssh

import io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity
import io.github.lordofpolls.shellwave.core.db.entities.PortForwardType
import java.net.BindException

/**
 * A forward bound to `0.0.0.0` is reachable from every device on the user's network, well
 * beyond this machine, so loopback-only is the default and a blank
 * [PortForwardEntity.bindAddress] falls back to it. Binding to all interfaces only ever
 * happens when a user types `0.0.0.0` themselves, which the UI spells out next to the field.
 */
const val LOOPBACK_ADDRESS = "127.0.0.1"

/** `BindException` means "port already in use" — the common, expected failure. */
fun describeForwardFailure(e: Throwable): String =
    if (e is BindException) "Port already in use" else e.message ?: "Failed to start forward"

/**
 * `RUNNING`/`FAILED` mirror the session's forward-start `Result`; `STOPPED` is either a
 * deliberate stop or the session reporting its forward loop ended with no error. A forward
 * with no entry in the published tunnels map has never been started this session: neither
 * stopped nor failed.
 */
enum class TunnelState { RUNNING, FAILED, STOPPED }

/** See `TunnelState`'s doc; [error] is non-null only for [TunnelState.FAILED]. */
data class TunnelStatus(val forwardId: Long, val state: TunnelState, val error: String? = null)

/**
 * Per-session port-forward state machine (T042), extracted from Android's `SessionManager`
 * so desktop sessions drive forwards through the same logic. The transport operations are
 * injected callbacks bound to whichever session implementation owns the SSH connection
 * (Android `SshConnection` today, desktop sessions next); this class owns only the
 * type dispatch, bind-address defaulting, and the published [TunnelStatus] map.
 *
 * [onUpdated] fires after every mutation with the new map (callers fold it into their
 * own session summaries / publish cycles).
 */
class PortForwardManager(
    private val startLocal: suspend (forwardId: Long, bindAddress: String, bindPort: Int, targetHost: String, targetPort: Int) -> Result<Unit>,
    private val startRemote: suspend (forwardId: Long, bindAddress: String, bindPort: Int, targetHost: String, targetPort: Int) -> Result<Unit>,
    private val startDynamic: suspend (forwardId: Long, bindAddress: String, bindPort: Int) -> Result<Unit>,
    private val stopForwardCallback: suspend (forwardId: Long) -> Unit,
    private val onUpdated: (Map<Long, TunnelStatus>) -> Unit = {},
) {
    var tunnels: Map<Long, TunnelStatus> = emptyMap()
        private set

    /**
     * Shared by the manual start path and the auto-start-on-connect path so the two can't
     * drift. [PortForwardType.DYNAMIC] needs no target; `LOCAL`/`REMOTE` fail with a
     * visible message if either target field is missing, as does an unrecognised `type`
     * string. Both can only come from a stale or corrupt row.
     */
    suspend fun start(forward: PortForwardEntity) {
        val bindAddress = forward.bindAddress?.takeIf { it.isNotBlank() } ?: LOOPBACK_ADDRESS
        val targetHost = forward.targetHost
        val targetPort = forward.targetPort
        val result =
            when (runCatching { PortForwardType.valueOf(forward.type) }.getOrNull()) {
                PortForwardType.LOCAL ->
                    if (targetHost == null || targetPort == null) {
                        Result.failure(IllegalStateException("Local forward is missing a target host/port"))
                    } else {
                        startLocal(
                            forward.id,
                            bindAddress,
                            forward.bindPort,
                            targetHost,
                            targetPort,
                        )
                    }

                PortForwardType.REMOTE ->
                    if (targetHost == null || targetPort == null) {
                        Result.failure(IllegalStateException("Remote forward is missing a target host/port"))
                    } else {
                        startRemote(
                            forward.id,
                            bindAddress,
                            forward.bindPort,
                            targetHost,
                            targetPort,
                        )
                    }

                PortForwardType.DYNAMIC -> startDynamic(
                    forward.id,
                    bindAddress,
                    forward.bindPort,
                )

                null -> Result.failure(IllegalStateException("Unrecognised forward type: ${forward.type}"))
            }
        tunnels =
            tunnels +
                (forward.id to
                    result.fold(
                        onSuccess = { TunnelStatus(forward.id, TunnelState.RUNNING) },
                        onFailure = {
                            TunnelStatus(
                                forward.id,
                                TunnelState.FAILED,
                                describeForwardFailure(it),
                            )
                        },
                    ))
        onUpdated(tunnels)
    }

    suspend fun stop(forwardId: Long) {
        stopForwardCallback(forwardId)
        tunnels = tunnels + (forwardId to TunnelStatus(forwardId, TunnelState.STOPPED))
        onUpdated(tunnels)
    }

    /** Session-reported termination: a forward loop ended on its own (or was stopped). */
    fun handleStopped(forwardId: Long, error: String?) {
        val state = if (error != null) TunnelState.FAILED else TunnelState.STOPPED
        tunnels = tunnels + (forwardId to TunnelStatus(forwardId, state, error))
        onUpdated(tunnels)
    }

    fun clear() {
        tunnels = emptyMap()
        onUpdated(tunnels)
    }
}
