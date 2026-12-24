package io.github.lordofpolls.shellwave.feature.settings

import io.github.lordofpolls.shellwave.core.db.DesktopDatabaseFactory
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * T048: Android↔Linux `shellwave-config` parity on the desktop stack — export carries no
 * sealed secret material, parse strips sealed columns, Android-only widget settings parse
 * harmlessly, and a full import into a fresh desktop database remaps ids.
 */
class ConfigPortabilityTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val credential =
        CredentialEntity(
            id = 3,
            type = "PASSWORD",
            label = "nas login",
            keystoreAlias = "vault_biometric_windowed",
            secretIv = byteArrayOf(1, 2, 3),
            secretCiphertext = "SEALED-SECRET-MARKER".toByteArray(),
            passphraseIv = byteArrayOf(4, 5, 6),
            passphraseCiphertext = "SEALED-PASSPHRASE-MARKER".toByteArray(),
            publicKeyText = "ssh-ed25519 AAAAC3Nz nas",
            createdAt = 1000,
        )

    private val host =
        HostEntity(
            id = 1,
            label = "nas",
            hostname = "10.0.0.4",
            port = 22,
            username = "polls",
            credentialId = 3,
            lastConnectedAt = null,
            createdAt = 1000,
            resilientSession = true,
            tmuxSessionName = "api-dev",
            macAddress = "3c:22:fb:01:02:03",
        )

    private fun exportJson() = buildConfigExport(
        hosts = listOf(host),
        credentials = listOf(credential),
        portForwards = emptyList(),
        scripts = emptyList(),
        terminalProfiles = emptyList(),
        colorSchemes = emptyList(),
        keyBarLayouts = emptyList(),
        settings = mapOf(
            "themeMode" to "DARK",
            "widgetPinnedScriptIds" to listOf(11L, 12L),
            "quickSettingsTileScriptId" to 11L,
        ),
        exportedAt = "2026-08-25T10:00:00Z",
    )

    @Test
    fun exportContainsNoSealedSecretMaterial() {
        val json = exportJson()
        assertFalse(json.contains("SEALED-SECRET-MARKER"))
        assertFalse(json.contains("SEALED-PASSPHRASE-MARKER"))
        assertFalse(json.contains("vault_biometric_windowed"))
        assertFalse(json.contains("secretIv"))
        assertTrue(json.contains("nas login")) // identity fields do travel
    }

    @Test
    fun parseStripsSealedColumnsAndKeepsAndroidOnlySettings() {
        val parsed = parseConfigImport(exportJson())
        val imported = parsed.credentials.single()
        assertNull(imported.keystoreAlias)
        assertNull(imported.secretIv)
        assertNull(imported.secretCiphertext)
        assertNull(imported.passphraseIv)
        assertNull(imported.passphraseCiphertext)
        assertEquals("ssh-ed25519 AAAAC3Nz nas", imported.publicKeyText)

        // Android-only widget settings parse cleanly (ignored by desktop applySettings
        // except id remapping, which finds no scripts here and drops them).
        assertEquals(listOf(11L, 12L), parsed.settings.widgetPinnedScriptIds)
        assertEquals(11L, parsed.settings.quickSettingsTileScriptId)
    }

    @Test
    fun importIntoDesktopDatabaseRemapsAndNullsSecrets() = runBlocking {
        val db = DesktopDatabaseFactory.create(File(tmp.root, "portability.db"))
        try {
            val store = DesktopKeyValueStore(File(tmp.root, "prefs.json"))
            val summary = ConfigImporter(db, store).importFromJson(exportJson())
            assertEquals(1, summary.hosts)
            assertEquals(1, summary.credentials)

            val hosts = db.hostDao().getById(1L)!!
            assertEquals("10.0.0.4", hosts.hostname)
            assertEquals("api-dev", hosts.tmuxSessionName)
            val cred = db.credentialDao().getById(hosts.credentialId)!!
            assertNull(cred.secretCiphertext)
            assertNull(cred.keystoreAlias)
        } finally {
            db.close()
        }
    }

    @Test
    fun parseConfigImportBackwardsCompatibleWithoutTmuxSessionName() {
        val legacyJson = """
            {
              "format": "shellwave-config",
              "version": 1,
              "hosts": [
                {
                  "id": 1,
                  "label": "legacy",
                  "hostname": "10.0.0.9",
                  "port": 22,
                  "username": "dev",
                  "credentialId": 2,
                  "resilientSession": true,
                  "createdAt": 1000
                }
              ],
              "credentials": [],
              "portForwards": [],
              "scripts": [],
              "terminalProfiles": [],
              "colourSchemes": [],
              "keyBarLayouts": []
            }
        """.trimIndent()
        val parsed = parseConfigImport(legacyJson)
        assertNull(parsed.hosts.single().tmuxSessionName)
    }

    @Test
    fun rejectsForeignAndNewerFormats() {
        assertThrows(IllegalArgumentException::class.java) {
            parseConfigImport("""{"format":"something-else","version":1}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseConfigImport("""{"format":"shellwave-config","version":99}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseConfigImport("not json at all")
        }
    }
}
