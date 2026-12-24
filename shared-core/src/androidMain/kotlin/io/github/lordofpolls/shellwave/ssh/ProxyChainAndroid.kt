package io.github.lordofpolls.shellwave.ssh

import androidx.fragment.app.FragmentActivity
import io.github.lordofpolls.shellwave.core.crypto.CredentialVault
import io.github.lordofpolls.shellwave.core.db.dao.HostDao
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity

/**
 * [resolveProxyChain] with each hop's own credential resolved through the same [CredentialVault]
 * every host uses. [activity] is forwarded unchanged, so a biometric-gated hop fails a background
 * run the same way a biometric-gated target does. Resolving a keyboard-interactive hop succeeds
 * here, since it only returns a provider, because that refusal belongs in
 * [ScriptRunner.runCaptureBackground], which checks the hops and the target together.
 *
 * [trigger] is forwarded unchanged into every hop's [CredentialVault.resolve], exactly like [activity].
 */
suspend fun resolveProxyHops(
    target: HostEntity,
    hostDao: HostDao,
    credentialVault: CredentialVault,
    activity: FragmentActivity?,
    trigger: CredentialVault.TriggerAuth? = null,
): List<ProxyHop> =
    resolveProxyChain(target, hostDao).map { host ->
        ProxyHop(
            host.hostname,
            host.port,
            host.username,
            credentialVault.resolve(host.credentialId, activity, trigger)
        )
    }

suspend fun resolveConnectionSpec(
    host: HostEntity,
    hostDao: HostDao,
    credentialVault: CredentialVault,
    activity: FragmentActivity?,
    trigger: CredentialVault.TriggerAuth? = null,
): ConnectionSpec {
    val authMethod = credentialVault.resolve(host.credentialId, activity, trigger)
    val hops = resolveProxyHops(host, hostDao, credentialVault, activity, trigger)
    return ConnectionSpec(
        host.hostname,
        host.port,
        host.username,
        authMethod,
        hostId = host.id,
        resilientSession = host.resilientSession,
        tmuxSessionName = host.tmuxSessionName,
        proxyHops = hops,
    )
}
