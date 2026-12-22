package io.github.lordofpolls.shellwave.core.crypto

import io.github.lordofpolls.shellwave.core.db.DesktopDatabaseFactory
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** T034: seal-on-save / resolve-on-connect round-trips through the desktop vault. */
class DesktopCredentialResolverTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fastArgon = Argon2Params(iterations = 2, memoryKiB = 1024, parallelism = 1)

    private fun unlockedProvider(dir: File): DesktopMasterKeyProvider {
        val p = DesktopMasterKeyProvider(
            stateDir = dir,
            portalSecretSource = PortalSecretSource { null },
            argonParams = fastArgon,
        )
        return p
    }

    @Test
    fun passwordSealResolveRoundTrip() = runBlocking {
        val db = DesktopDatabaseFactory.create(File(tmp.root, "t1.db"))
        try {
            val master = unlockedProvider(tmp.root)
            assertTrue(master.unlockWithPassphrase("pw".toCharArray()).isSuccess)
            val resolver = DesktopCredentialResolver(db.credentialDao(), master)

            val id = resolver.sealNewCredential(
                CredentialType.PASSWORD, "example.com", "hunter2".toByteArray(),
            )
            val row = db.credentialDao().getById(id)!!
            assertEquals(VaultAliases.PASSPHRASE, row.keystoreAlias)
            assertTrue(row.secretIv != null && row.secretCiphertext != null)
            // Ciphertext must not contain the plaintext.
            assertFalse(row.secretCiphertext!!.toString(Charsets.ISO_8859_1).contains("hunter2"))
            assertTrue(resolver.hasSealedSecret(row))

            val auth = resolver.resolveAuthMethod(row)
            assertEquals(AuthMethod.Password("hunter2"), auth)
        } finally {
            db.close()
        }
    }

    @Test
    fun privateKeySealResolveRoundTripWithPassphraseAndCert() = runBlocking {
        val pemKey = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            .generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" +
            java.util.Base64.getMimeEncoder().encodeToString(pemKey.private.encoded) +
            "\n-----END PRIVATE KEY-----\n"

        val db = DesktopDatabaseFactory.create(File(tmp.root, "t2.db"))
        try {
            val master = unlockedProvider(tmp.root)
            assertTrue(master.unlockWithPassphrase("vault-pw".toCharArray()).isSuccess)
            val resolver = DesktopCredentialResolver(db.credentialDao(), master)

            val publicLine = DesktopCredentialResolver.publicKeyLineOf(pem, null, "mykey")
            assertNotNull(publicLine)
            assertTrue(publicLine!!.startsWith("ssh-rsa "))

            val id = resolver.sealNewCredential(
                type = CredentialType.PRIVATE_KEY,
                label = "example.com",
                secret = pem.toByteArray(),
                passphrase = "keypass".toByteArray(),
                publicKeyText = publicLine,
                certificate = "sshcert",
            )
            val row = db.credentialDao().getById(id)!!
            val auth = resolver.resolveAuthMethod(row) as AuthMethod.PrivateKey
            assertEquals(pem, auth.privateKeyPem)
            assertEquals("keypass", auth.passphrase)
            assertEquals("sshcert", auth.certificate)
        } finally {
            db.close()
        }
    }

    @Test
    fun legacyRowUpgradesInPlaceAndLockedVaultRefuses() = runBlocking {
        val db = DesktopDatabaseFactory.create(File(tmp.root, "t3.db"))
        try {
            val master = unlockedProvider(tmp.root)
            val resolver = DesktopCredentialResolver(db.credentialDao(), master)

            // Imported/legacy row: no sealed secret.
            val legacyId = db.credentialDao().insert(
                CredentialEntity(
                    type = "PASSWORD", label = "old", keystoreAlias = null,
                    secretIv = null, secretCiphertext = null,
                    passphraseIv = null, passphraseCiphertext = null,
                    publicKeyText = null, createdAt = 1L,
                )
            )
            val legacy = db.credentialDao().getById(legacyId)!!
            assertFalse(resolver.hasSealedSecret(legacy))
            assertNull(resolver.resolveAuthMethod(legacy))

            // Sealing while locked must refuse (no plaintext fallback).
            var refused = false
            try {
                resolver.sealIntoExisting(legacy, "pw2".toByteArray())
            } catch (e: IllegalStateException) {
                refused = true
            }
            assertTrue(refused)

            assertTrue(master.unlockWithPassphrase("vault-pw".toCharArray()).isSuccess)
            resolver.sealIntoExisting(legacy, "pw2".toByteArray())
            val upgraded = db.credentialDao().getById(legacyId)!!
            assertTrue(resolver.hasSealedSecret(upgraded))
            assertEquals(AuthMethod.Password("pw2"), resolver.resolveAuthMethod(upgraded))
        } finally {
            db.close()
        }
    }
}
