package io.github.lordofpolls.shellwave.core.crypto

import io.github.lordofpolls.shellwave.core.db.dao.CredentialDao
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.opensshPublicKeyLine
import io.github.lordofpolls.shellwave.ssh.publicKeyComment
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.userauth.password.PasswordUtils
import java.io.File

/**
 * Desktop counterpart of Android's `CredentialVault` row ↔ [AuthMethod] mapping (T034):
 * seals secrets into [CredentialEntity] sealed columns via the [MasterKeyProvider]
 * (`vault_portal` / `vault_passphrase` aliases) at save time and unseals them at connect
 * time. Rows imported without secrets (`keystoreAlias == null`, e.g. from a config import)
 * are detected via [hasSealedSecret] and can be upgraded in place with [sealIntoExisting].
 *
 * `KEYBOARD_INTERACTIVE` rows store nothing by design and `HARDWARE_KEY` rows are
 * Android-Keystore-only (desktop hardware auth goes through the host agent, T033), so
 * [resolveAuthMethod] returns null for both — callers prompt or use the agent instead.
 */
class DesktopCredentialResolver(
    private val credentialDao: CredentialDao,
    private val masterKey: MasterKeyProvider,
) {

    /** Seals a brand-new credential row and returns its id. Throws if the vault is locked. */
    suspend fun sealNewCredential(
        type: CredentialType,
        label: String?,
        secret: ByteArray?,
        passphrase: ByteArray? = null,
        publicKeyText: String? = null,
        certificate: String? = null,
    ): Long {
        val alias = currentAlias()
        val sealed = secret?.let { masterKey.seal(alias, it) }
        val sealedPassphrase = passphrase?.takeIf { it.isNotEmpty() }?.let { masterKey.seal(alias, it) }
        return credentialDao.insert(
            CredentialEntity(
                type = type.name,
                label = label,
                keystoreAlias = if (sealed != null || sealedPassphrase != null) alias else null,
                secretIv = sealed?.iv,
                secretCiphertext = sealed?.ciphertext,
                passphraseIv = sealedPassphrase?.iv,
                passphraseCiphertext = sealedPassphrase?.ciphertext,
                publicKeyText = publicKeyText,
                createdAt = System.currentTimeMillis(),
                certificate = certificate,
            )
        )
    }

    /** Seals [secret] into an existing (e.g. imported, secret-less) row, preserving its type. */
    suspend fun sealIntoExisting(
        credential: CredentialEntity,
        secret: ByteArray,
        passphrase: ByteArray? = null,
    ) {
        val alias = currentAlias()
        val sealed = masterKey.seal(alias, secret)
        val sealedPassphrase = passphrase?.takeIf { it.isNotEmpty() }?.let { masterKey.seal(alias, it) }
        credentialDao.updateSealed(
            id = credential.id,
            keystoreAlias = alias,
            secretIv = sealed.iv,
            secretCiphertext = sealed.ciphertext,
            passphraseIv = sealedPassphrase?.iv,
            passphraseCiphertext = sealedPassphrase?.ciphertext,
        )
    }

    /**
     * Turns a sealed row into a live [AuthMethod], or null when the row type carries no
     * unsealable secret on desktop (keyboard-interactive / hardware-key) or has none stored.
     * Throws IllegalStateException when the vault is locked.
     */
    suspend fun resolveAuthMethod(credential: CredentialEntity): AuthMethod? {
        if (!hasSealedSecret(credential)) return null
        val alias = credential.keystoreAlias ?: return null
        val secret = masterKey.unseal(
            alias,
            SealedBox(credential.secretIv!!, credential.secretCiphertext!!),
        )
        val passphrase = if (credential.passphraseIv != null && credential.passphraseCiphertext != null) {
            masterKey.unseal(
                alias,
                SealedBox(credential.passphraseIv, credential.passphraseCiphertext),
            )?.toString(Charsets.UTF_8)
        } else {
            null
        }
        return when (CredentialType.valueOf(credential.type)) {
            CredentialType.PASSWORD -> AuthMethod.Password(secret.toString(Charsets.UTF_8))
            CredentialType.PRIVATE_KEY -> AuthMethod.PrivateKey(
                privateKeyPem = secret.toString(Charsets.UTF_8),
                passphrase = passphrase,
                certificate = credential.certificate,
            )
            CredentialType.KEYBOARD_INTERACTIVE, CredentialType.HARDWARE_KEY -> null
        }
    }

    fun hasSealedSecret(entity: CredentialEntity): Boolean =
        when (CredentialType.valueOf(entity.type)) {
            CredentialType.KEYBOARD_INTERACTIVE -> true
            CredentialType.HARDWARE_KEY -> entity.keystoreAlias != null
            CredentialType.PASSWORD, CredentialType.PRIVATE_KEY ->
                entity.keystoreAlias != null && entity.secretIv != null && entity.secretCiphertext != null
        }

    private fun currentAlias(): String =
        if (masterKey.capabilities.value.mode == VaultUnlockMode.PORTAL_AUTO_UNLOCK) {
            VaultAliases.PORTAL
        } else {
            VaultAliases.PASSPHRASE
        }

    companion object {
        /**
         * Derives the OpenSSH public-key line for a PEM + optional passphrase (the desktop
         * twin of the app's `publicKeyLineOf`, without any Android resolver). Best-effort:
         * wrong passphrase/unparseable key yields null rather than throwing at save time.
         */
        fun publicKeyLineOf(privateKeyPem: String, passphrase: String?, label: String?): String? =
            runCatching {
                val finder = passphrase?.takeIf { it.isNotEmpty() }
                    ?.let { PasswordUtils.createOneOff(it.toCharArray()) }
                val provider = SSHClient().loadKeys(privateKeyPem, null, finder)
                opensshPublicKeyLine(provider.public, publicKeyComment(label))
            }.getOrNull()

        /** Reads a private-key file at save time so the PEM itself can be sealed (T034). */
        fun readKeyFile(path: String): String? =
            runCatching { File(path).readText() }.getOrNull()
    }
}
