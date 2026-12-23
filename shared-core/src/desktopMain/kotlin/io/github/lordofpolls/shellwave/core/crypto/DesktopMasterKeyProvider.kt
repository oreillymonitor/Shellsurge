package io.github.lordofpolls.shellwave.core.crypto

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Argon2id cost parameters. Defaults follow OWASP's second recommendation (64 MiB, t=3). */
data class Argon2Params(
    val iterations: Int = 3,
    val memoryKiB: Int = 65_536,
    val parallelism: Int = 1,
    val keyLengthBytes: Int = 32,
)

/**
 * Linux desktop [MasterKeyProvider] (T032): XDG Secret Portal auto-unlock where available,
 * Argon2id master-passphrase fallback otherwise — never plaintext (data-model.md §2).
 *
 * - **Portal mode** (`vault_portal`): the wrapping key is derived per alias from the portal
 *   secret (SHA-256 of secret+alias) and cached in memory; the lock state is always
 *   `UNLOCKED` because the portal re-mints per session, and [lock] only drops the cache.
 * - **Passphrase mode** (`vault_passphrase`): a random 16-byte salt plus Argon2id parameters
 *   derive the wrapping key; a sealed key-check value (`vault_passphrase.bin`, mode 0600)
 *   verifies passphrases across restarts. Locks on [lock], app quit (process death), or idle
 *   timeout ([idleLockMinutesProvider], default 15 min, 0 = never idle-lock).
 *
 * Every [seal] uses a fresh 96-bit IV under AES-256-GCM (128-bit tag); the derived key is
 * zeroized on lock. Time and costs are injectable for tests.
 */
class DesktopMasterKeyProvider(
    private val stateDir: File,
    private val portalSecretSource: PortalSecretSource = DesktopSecretSources.default(),
    private val useSystemKeyringProvider: () -> Boolean = { true },
    private val idleLockMinutesProvider: () -> Int = { DEFAULT_IDLE_LOCK_MINUTES },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val argonParams: Argon2Params = Argon2Params(),
    private val random: SecureRandom = SecureRandom(),
) : MasterKeyProvider {

    private val saltFile: File = stateDir.resolve(PASSPHRASE_FILE_NAME)

    // Portal-derived cache: alias -> key bytes. Cleared wholesale on lock().
    private val portalKeys = mutableMapOf<String, ByteArray>()
    private var portalSecret: ByteArray? = null

    // Passphrase-derived wrapping key; null while locked. Zeroized on lock.
    private var passphraseKey: ByteArray? = null

    private var lastActivityMillis: Long = nowMillis()

    private val _capabilities = MutableStateFlow(resolveInitialCapabilities())
    override val capabilities: StateFlow<VaultCapabilities> = _capabilities.asStateFlow()

    override suspend fun seal(alias: String, plaintext: ByteArray): SealedBox {
        enforceIdleTimeout()
        val key = requireUnlockedKey(alias)
        return sealWith(key, plaintext)
    }

    override suspend fun unseal(alias: String, box: SealedBox): ByteArray {
        enforceIdleTimeout()
        val key = requireUnlockedKey(alias)
        return openWith(key, box)
    }

    override suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit> = runCatching {
        require(passphrase.isNotEmpty()) { "passphrase must not be empty" }
        val passwordBytes = String(passphrase).toByteArray(Charsets.UTF_8)
        try {
            if (!saltFile.exists()) {
                // First setup: mint salt + key-check, persist (0600), unlock.
                val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
                val key = deriveArgonKey(passwordBytes, salt)
                passphraseKey?.fill(0)
                passphraseKey = key
                val check = sealWith(key, KEY_CHECK_PLAINTEXT)
                writeSaltFile(salt, check)
                logger.info("desktop vault passphrase initialized")
            } else {
                val (salt, check) = readSaltFile()
                val key = deriveArgonKey(passwordBytes, salt)
                val opened = openWith(key, check)
                check(opened.contentEquals(KEY_CHECK_PLAINTEXT)) { "wrong vault passphrase" }
                passphraseKey?.fill(0)
                passphraseKey = key
            }
            lastActivityMillis = nowMillis()
            publishCapabilities()
        } finally {
            passwordBytes.fill(0)
        }
    }

    override fun lock() {
        passphraseKey?.fill(0)
        passphraseKey = null
        portalKeys.values.forEach { it.fill(0) }
        portalKeys.clear()
        portalSecret?.fill(0)
        portalSecret = null
        publishCapabilities()
    }

    override fun recordUserActivity() {
        lastActivityMillis = nowMillis()
    }

    /** Applies the idle-timeout rule now (also invoked at the top of seal/unseal). */
    internal fun enforceIdleTimeout() {
        val idleMinutes = idleLockMinutesProvider()
        if (idleMinutes <= 0) return
        if (passphraseKey == null) return
        if (nowMillis() - lastActivityMillis > idleMinutes * 60_000L) {
            logger.info("desktop vault auto-locked after {} min idle", idleMinutes)
            lock()
        }
    }

    /** Returns true when a system keyring / portal secret is reachable right now. */
    fun isSystemKeyringAvailable(): Boolean {
        val existing = portalSecret
        if (existing != null && existing.isNotEmpty()) return true
        val retrieved = runCatching { portalSecretSource.retrieveSecret() }.getOrNull()
        return if (retrieved != null && retrieved.isNotEmpty()) {
            portalSecret = retrieved
            true
        } else {
            false
        }
    }

    /** Re-evaluates unlock mode (e.g. after toggling system keyring preference). */
    fun reevaluateUnlockMode() {
        _capabilities.value = resolveInitialCapabilities()
    }

    /**
     * Switches off passphrase mode onto the system keyring by removing `vault_passphrase.bin`
     * and clearing the in-memory passphrase key. Callers must migrate any passphrase-sealed
     * credentials BEFORE calling this so nothing is orphaned.
     */
    fun switchToSystemKeyring(): Boolean {
        passphraseKey?.fill(0)
        passphraseKey = null
        runCatching { Files.deleteIfExists(saltFile.toPath()) }
        val next = resolveInitialCapabilities()
        _capabilities.value = next
        return next.mode == VaultUnlockMode.PORTAL_AUTO_UNLOCK
    }

    private fun resolveInitialCapabilities(): VaultCapabilities {
        // Never silently switch away from an existing passphrase vault file: that would
        // orphan credentials already sealed under VaultAliases.PASSPHRASE.
        if (useSystemKeyringProvider() && !saltFile.exists()) {
            val secret = portalSecret?.takeIf { it.isNotEmpty() }
                ?: runCatching { portalSecretSource.retrieveSecret() }.getOrNull()
            if (secret != null && secret.isNotEmpty()) {
                portalSecret = secret
                return VaultCapabilities(VaultUnlockMode.PORTAL_AUTO_UNLOCK, VaultLockState.UNLOCKED)
            }
        }
        return VaultCapabilities(
            VaultUnlockMode.PASSPHRASE,
            if (saltFile.exists()) VaultLockState.LOCKED_PASSPHRASE else VaultLockState.UNINITIALIZED_PASSPHRASE,
        )
    }

    private fun publishCapabilities() {
        val current = _capabilities.value
        val next = when (current.mode) {
            VaultUnlockMode.PORTAL_AUTO_UNLOCK ->
                VaultCapabilities(current.mode, VaultLockState.UNLOCKED)
            VaultUnlockMode.PLATFORM_KEYSTORE -> current
            VaultUnlockMode.PASSPHRASE -> VaultCapabilities(
                current.mode,
                when {
                    passphraseKey != null -> VaultLockState.UNLOCKED
                    saltFile.exists() -> VaultLockState.LOCKED_PASSPHRASE
                    else -> VaultLockState.UNINITIALIZED_PASSPHRASE
                },
            )
        }
        _capabilities.value = next
    }

    private fun requireUnlockedKey(alias: String): ByteArray {
        _capabilities.value.mode.let { mode ->
            when (mode) {
                VaultUnlockMode.PORTAL_AUTO_UNLOCK -> {
                    val secret = portalSecret
                        ?: portalSecretSource.retrieveSecret()?.also { portalSecret = it }
                        ?: error("vault is locked: secret portal unavailable")
                    return portalKeys.getOrPut(alias) { derivePortalKey(secret, alias) }
                }
                VaultUnlockMode.PASSPHRASE -> {
                    return passphraseKey ?: error("vault is locked: enter the master passphrase")
                }
                VaultUnlockMode.PLATFORM_KEYSTORE -> error("desktop provider misconfigured as platform keystore")
            }
        }
    }

    private fun derivePortalKey(secret: ByteArray, alias: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(secret)
        digest.update(0)
        return digest.digest(alias.toByteArray(Charsets.UTF_8))
    }

    private fun deriveArgonKey(passwordBytes: ByteArray, salt: ByteArray): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withIterations(argonParams.iterations)
            .withMemoryAsKB(argonParams.memoryKiB)
            .withParallelism(argonParams.parallelism)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        return ByteArray(argonParams.keyLengthBytes).also { generator.generateBytes(passwordBytes, it) }
    }

    private fun sealWith(key: ByteArray, plaintext: ByteArray): SealedBox {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val ciphertext = cipher.doFinal(plaintext)
        return SealedBox(iv = cipher.iv.copyOf(), ciphertext = ciphertext)
    }

    private fun openWith(key: ByteArray, box: SealedBox): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, box.iv))
        return cipher.doFinal(box.ciphertext)
    }

    // salt(16) || iv(12) || ciphertext(check) — written atomically via temp file + rename.
    private fun writeSaltFile(salt: ByteArray, check: SealedBox) {
        stateDir.mkdirs()
        val tmp = File(stateDir, "$PASSPHRASE_FILE_NAME.tmp")
        tmp.writeBytes(salt + check.iv + check.ciphertext)
        runCatching {
            Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
        if (!tmp.renameTo(saltFile)) {
            tmp.copyTo(saltFile, overwrite = true)
            tmp.delete()
        }
        runCatching {
            Files.setPosixFilePermissions(saltFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
    }

    private fun readSaltFile(): Pair<ByteArray, SealedBox> {
        val raw = saltFile.readBytes()
        require(raw.size > SALT_BYTES + IV_BYTES) { "corrupt vault passphrase file" }
        val salt = raw.copyOfRange(0, SALT_BYTES)
        val iv = raw.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val ciphertext = raw.copyOfRange(SALT_BYTES + IV_BYTES, raw.size)
        return salt to SealedBox(iv = iv, ciphertext = ciphertext)
    }

    companion object {
        const val DEFAULT_IDLE_LOCK_MINUTES = 15
        const val PASSPHRASE_FILE_NAME = "vault_passphrase.bin"

        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_BYTES = 12
        private const val SALT_BYTES = 16
        private val KEY_CHECK_PLAINTEXT = "shellsurge-vault-key-check-v1".toByteArray(Charsets.UTF_8)
        private val logger = LoggerFactory.getLogger("DesktopMasterKeyProvider")
    }
}
