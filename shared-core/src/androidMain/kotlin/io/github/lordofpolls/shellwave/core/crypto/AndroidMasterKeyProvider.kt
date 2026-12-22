package io.github.lordofpolls.shellwave.core.crypto

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [MasterKeyProvider] over Android Keystore via [VaultCrypto] (T031).
 *
 * Android has no app-level lock state: Keystore keys are usable while the device is unlocked,
 * and biometric aliases enforce their own authentication windows at the OS level, so
 * capabilities are permanently `PLATFORM_KEYSTORE` / `UNLOCKED`, [lock] is a no-op, and
 * passphrase unlock is unsupported.
 *
 * [seal]/[unseal] delegate straight to [VaultCrypto]'s fresh-cipher path. That covers
 * `ALIAS_DEFAULT` always, and `ALIAS_BIOMETRIC_WINDOWED` whenever its 30s window is satisfied
 * (outside the window Keystore throws `UserNotAuthenticatedException`, which `CredentialVault`
 * catches to prompt via `BiometricGate`). The legacy per-use `ALIAS_BIOMETRIC` needs a
 * CryptoObject-bound cipher from the gate, so it does not go through this provider — existing
 * rows under that alias keep decrypting through `CredentialVault`'s gate flow until resealed.
 */
class AndroidMasterKeyProvider(
    private val vaultCrypto: VaultCrypto = VaultCrypto(),
) : MasterKeyProvider {

    private val _capabilities = MutableStateFlow(
        VaultCapabilities(VaultUnlockMode.PLATFORM_KEYSTORE, VaultLockState.UNLOCKED)
    )
    override val capabilities: StateFlow<VaultCapabilities> = _capabilities.asStateFlow()

    /** Keystore key creation, forwarded so callers need not depend on [VaultCrypto] directly. */
    fun ensureSealingKey(alias: String, requireBiometric: Boolean) =
        vaultCrypto.ensureKey(alias, requireBiometric)

    override suspend fun seal(alias: String, plaintext: ByteArray): SealedBox =
        vaultCrypto.seal(alias, plaintext)

    override suspend fun unseal(alias: String, box: SealedBox): ByteArray =
        vaultCrypto.open(alias, box)

    override suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit> =
        Result.failure(UnsupportedOperationException("Android vault has no passphrase mode"))

    override fun lock() = Unit

    override fun recordUserActivity() = Unit
}
