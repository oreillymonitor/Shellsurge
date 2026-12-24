package io.github.lordofpolls.shellwave.core.db

import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * JVM/desktop parity for the shared Room v12 schema (T009): the desktop factory opens
 * the same database Android ships, DAO round-trips persist across reopen, and the
 * v12-only `confirmEachSignature` column exists. Step-by-step migration coverage
 * stays with Android's MigrationTestHelper against the same exported schema JSONs
 * in shared-core/schemas - this test pins that the bundled-sqlite desktop stack
 * produces a compatible schema (identity hash comes from the shared JSON).
 */
class RoomMigrationParityTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private suspend fun <R> withDb(file: File, block: suspend (ShellwaveDatabase) -> R): R {
        val db = DesktopDatabaseFactory.create(file)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun desktopOpensV12SchemaAndRoundTripsHostAndCredential() = runBlocking {
        val dbFile = File(tmp.root, "shellwave.db")

        val credentialId = withDb(dbFile) { db ->
            val id = db.credentialDao().insert(
                CredentialEntity(
                    type = "PASSWORD",
                    label = "parity key",
                    keystoreAlias = "vault_portal",
                    secretIv = ByteArray(12) { it.toByte() },
                    secretCiphertext = ByteArray(32) { it.toByte() },
                    passphraseIv = null,
                    passphraseCiphertext = null,
                    publicKeyText = null,
                    createdAt = 1_700_000_000_000L,
                    certificate = null,
                    confirmEachSignature = true,
                )
            )
            val hostId = db.hostDao().insert(
                HostEntity(
                    label = "nas",
                    hostname = "192.0.2.10",
                    port = 2222,
                    username = "morningbus",
                    credentialId = id,
                    lastConnectedAt = null,
                    createdAt = 1_700_000_000_000L,
                    resilientSession = true,
                    tmuxSessionName = "api",
                )
            )
            val hosts = db.hostDao().observeAll().first()
            assertEquals(1, hosts.size)
            assertEquals(hostId, hosts.single().id)
            assertEquals(2222, hosts.single().port)
            assertEquals("[]", hosts.single().agentKeyIdsJson)
            assertEquals("api", hosts.single().tmuxSessionName)
            id
        }

        // Reopen the same file: data persists and the v12/v13 columns survived.
        withDb(dbFile) { reopened ->
            val hosts = reopened.hostDao().observeAll().first()
            assertEquals(1, hosts.size)
            assertEquals("api", hosts.single().tmuxSessionName)
            val credential = reopened.credentialDao().getById(credentialId)
            assertNotNull(credential)
            assertTrue(credential!!.confirmEachSignature)
        }
    }
}
