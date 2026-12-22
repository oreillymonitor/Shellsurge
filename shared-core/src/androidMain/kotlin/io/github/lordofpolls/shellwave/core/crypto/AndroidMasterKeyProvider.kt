package io.github.lordofpolls.shellwave.core.crypto

import android.security.keystore.UserNotAuthenticatedException
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [MasterKeyProvider] over Android Keystore via [VaultCrypto] + [BiometricGate] (T031).
 *
 * Android has no app-level lock state: Keystore keys are usable while the device is
 * unlocked, and biometric aliases enforce their own authentication windows at the OS
 * level, so capabilities are permanently `PLATFORM_KEYSTORE` / `UNLOCKED`, [lock] is a
 * no-op, and passphrase unlock is unsupported.
 *
 * All three aliases are covered:
 * - `ALIAS_DEFAULT`: fresh-cipher seal/open directly.
 * - `ALIAS_BIOMETRIC_WINDOWED`: direct attempt first; on
 *   [UserNotAuthenticatedException] the gate prompts (bare form — a time-bound key cannot
 *   init before auth) and the operation retries inside the opened window.
 * - `ALIAS_BIOMETRIC` (legacy per-use): the cipher is created, bound through
 *   `BiometricGate.authenticate(activity, cipher)` as a CryptoObject, and used authenticated.
 *
 * Biometric aliases require an activity from [activityProvider] plus a [biometricGate];
 * without either they fail with [IllegalStateException] instead of falling back silently.
 * [CredentialVault] keeps its own gate flow for now (it predates this provider and passes
 * per-operation activities/titles); this provider is the contract-complete path for
 * shared-core callers.
 */
class AndroidMasterKeyProvider(
    private val vaultCrypto: VaultCrypto = VaultCrypto(),
    private val biometricGate: BiometricGate? = null,
    private val activityProvider: () -> FragmentActivity? = { null },
) : MasterKeyProvider {

    private val _capabilities = MutableStateFlow(
        VaultCapabilities(VaultUnlockMode.PLATFORM_KEYSTORE, VaultLockState.UNLOCKED)
    )
    override val capabilities: StateFlow<VaultCapabilities> = _capabilities.asStateFlow()

    /** Keystore key creation, forwarded so callers need not depend on [VaultCrypto] directly. */
    fun ensureSealingKey(alias: String, requireBiometric: Boolean) =
        vaultCrypto.ensureKey(alias, requireBiometric)

    override suspend fun seal(alias: String, plaintext: ByteArray): SealedBox =
        when (alias) {
            VaultCrypto.ALIAS_BIOMETRIC -> {
                val cipher = vaultCrypto.newEncryptCipher(alias)
                vaultCrypto.seal(alias, plaintext, authenticatedCipher(cipher))
            }
            VaultCrypto.ALIAS_BIOMETRIC_WINDOWED -> runWithWindowedAuth(alias) {
                vaultCrypto.seal(alias, plaintext)
            }
            else -> vaultCrypto.seal(alias, plaintext)
        }

    override suspend fun unseal(alias: String, box: SealedBox): ByteArray =
        when (alias) {
            VaultCrypto.ALIAS_BIOMETRIC -> {
                val cipher = vaultCrypto.newDecryptCipher(alias, box.iv)
                vaultCrypto.open(alias, box, authenticatedCipher(cipher))
            }
            VaultCrypto.ALIAS_BIOMETRIC_WINDOWED -> runWithWindowedAuth(alias) {
                vaultCrypto.open(alias, box)
            }
            else -> vaultCrypto.open(alias, box)
        }

    override suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit> =
        Result.failure(UnsupportedOperationException("Android vault has no passphrase mode"))

    override fun lock() = Unit

    override fun recordUserActivity() = Unit

    private suspend fun authenticatedCipher(cipher: javax.crypto.Cipher): javax.crypto.Cipher {
        val gate = biometricGate ?: error("biometric alias requires a BiometricGate")
        val activity = activityProvider() ?: error("biometric alias requires a FragmentActivity")
        return gate.authenticate(activity, cipher, PROMPT_TITLE)
    }

    private suspend fun <T> runWithWindowedAuth(alias: String, block: () -> T): T =
        try {
            block()
        } catch (e: UserNotAuthenticatedException) {
            val gate = biometricGate ?: throw e
            val activity = activityProvider() ?: throw e
            gate.authenticate(activity, PROMPT_TITLE)
            block()
        }

    private companion object {
        const val PROMPT_TITLE = "Unlock credential"
    }
}
