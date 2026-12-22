package io.github.lordofpolls.shellwave.ssh

import net.schmizz.sshj.userauth.keyprovider.KeyProvider

/**
 * Desktop actual for the hardware-key hook (T042): Android Keystore keys do not exist on
 * Linux; hardware-token auth goes through the host agent (`DesktopSshAgentProvider`, T033).
 * Throwing here surfaces that gap honestly instead of silently mis-authenticating.
 */
actual fun hardwareKeyProviderFor(authMethod: AuthMethod.HardwareKey): KeyProvider {
    throw UnsupportedOperationException(
        "HardwareKey credentials are Android-Keystore-only; use the host SSH agent on desktop"
    )
}
