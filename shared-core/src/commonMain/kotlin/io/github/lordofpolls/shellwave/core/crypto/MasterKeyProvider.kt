package io.github.lordofpolls.shellwave.core.crypto

import kotlinx.coroutines.flow.StateFlow

/** Ciphertext plus the GCM IV it was sealed with. Never reuse an IV — see [MasterKeyProvider.seal]. */
data class SealedBox(val iv: ByteArray, val ciphertext: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SealedBox) return false
        return iv.contentEquals(other.iv) && ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertext.contentHashCode()
}

/** The `keystoreAlias` values Linux rows are sealed under (data-model.md §1–2). */
object VaultAliases {
    /** XDG Secret Portal wrapping key (`org.freedesktop.portal.Secret`, auto-unlock). */
    const val PORTAL = "vault_portal"

    /** Argon2id-derived passphrase wrapping key (fallback when no Secret Portal). */
    const val PASSPHRASE = "vault_passphrase"
}

/**
 * Vault lifecycle states on Linux (data-model.md §2): the Secret Portal unlocks automatically
 * with the desktop session; without a portal the vault is passphrase-gated and locks on manual
 * lock, app quit (process death — no persisted Terminated state), or idle timeout.
 */
enum class VaultLockState {
    /** No portal and no passphrase set yet; first secret write must set one up. */
    UNINITIALIZED_PASSPHRASE,

    /** Passphrase mode, currently locked (manual lock, idle timeout, or cold start). */
    LOCKED_PASSPHRASE,

    /** Secrets can be sealed/unsealed now (portal auto-unlock or passphrase entered). */
    UNLOCKED,
}

/** How this platform's vault key is held. */
enum class VaultUnlockMode {
    /** `org.freedesktop.portal.Secret` per-app secret (Linux primary). */
    PORTAL_AUTO_UNLOCK,

    /** Argon2id master passphrase (Linux fallback). */
    PASSPHRASE,

    /** Platform keystore with no app-level lock concept (Android Keystore). */
    PLATFORM_KEYSTORE,
}

data class VaultCapabilities(
    val mode: VaultUnlockMode,
    val lockState: VaultLockState,
) {
    val isUnlocked: Boolean get() = lockState == VaultLockState.UNLOCKED
    val requiresSetup: Boolean get() = lockState == VaultLockState.UNINITIALIZED_PASSPHRASE
}

/**
 * Abstracts AES-256-GCM key wrapping across Android Keystore and Linux Desktop
 * (contracts/platform-interfaces.md §2, T030).
 *
 * Invariants: every [seal] call uses a fresh 96-bit random IV (`AES/GCM/NoPadding`, 128-bit
 * auth tag — the platform implementations guarantee this). On Linux the primary source is the
 * Secret Portal; when it is unavailable the provider **refuses plaintext fallback** and
 * requires passphrase setup/unlock instead.
 */
interface MasterKeyProvider {
    val capabilities: StateFlow<VaultCapabilities>

    suspend fun seal(alias: String, plaintext: ByteArray): SealedBox

    suspend fun unseal(alias: String, box: SealedBox): ByteArray

    /** Argon2id fallback unlock/setup (Linux passphrase mode); unsupported elsewhere. */
    suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit>

    /** Zeroizes any in-memory derived key and transitions to the locked state. */
    fun lock()

    /** Resets the idle-lock timer (passphrase mode, default 15 min; no-op elsewhere). */
    fun recordUserActivity()
}
