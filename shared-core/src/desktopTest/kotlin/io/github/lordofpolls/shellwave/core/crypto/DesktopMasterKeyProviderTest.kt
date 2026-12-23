package io.github.lordofpolls.shellwave.core.crypto

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * T028: portal auto-unlock, Argon2id setup/unlock (incl. wrong-passphrase refusal),
 * lock-state transitions, idle auto-lock, and sealed-box IV uniqueness.
 * Argon2 costs are lowered via injection so the suite stays fast; production defaults
 * are the OWASP 64 MiB/t=3 parameters.
 */
class DesktopMasterKeyProviderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fastArgon = Argon2Params(iterations = 2, memoryKiB = 1024, parallelism = 1)
    private val noPortal = PortalSecretSource { null }

    private fun provider(
        dir: File = tmp.root,
        portal: PortalSecretSource = noPortal,
        now: () -> Long = { 1_000_000L },
        idleMinutes: Int = 15,
    ) = DesktopMasterKeyProvider(
        stateDir = dir,
        portalSecretSource = portal,
        idleLockMinutesProvider = { idleMinutes },
        nowMillis = now,
        argonParams = fastArgon,
    )

    @Test
    fun portalModeAutoUnlocksAndRoundTrips() = runBlocking {
        val secret = ByteArray(32) { it.toByte() }
        val p = provider(portal = PortalSecretSource { secret.copyOf() })
        assertEquals(VaultUnlockMode.PORTAL_AUTO_UNLOCK, p.capabilities.value.mode)
        assertEquals(VaultLockState.UNLOCKED, p.capabilities.value.lockState)
        assertTrue(p.capabilities.value.isUnlocked)

        val box = p.seal(VaultAliases.PORTAL, "s3cret".toByteArray())
        assertArrayEquals("s3cret".toByteArray(), p.unseal(VaultAliases.PORTAL, box))
    }

    @Test
    fun passphraseSetupUnlockAndPersistenceAcrossInstances() = runBlocking {
        val p = provider()
        assertEquals(VaultLockState.UNINITIALIZED_PASSPHRASE, p.capabilities.value.lockState)
        assertTrue(p.capabilities.value.requiresSetup)

        assertTrue(p.unlockWithPassphrase("correct horse".toCharArray()).isSuccess)
        assertEquals(VaultLockState.UNLOCKED, p.capabilities.value.lockState)
        val box = p.seal(VaultAliases.PASSPHRASE, "hunter2".toByteArray())

        // Salt/key-check file persisted with 0600.
        val saltFile = File(tmp.root, DesktopMasterKeyProvider.PASSPHRASE_FILE_NAME)
        assertTrue(saltFile.exists())
        assertEquals(
            "rw-------",
            PosixFilePermissions.toString(Files.getPosixFilePermissions(saltFile.toPath())),
        )

        // Fresh cold instance: locked, wrong passphrase refused, right one unseals old box.
        val cold = provider()
        assertEquals(VaultLockState.LOCKED_PASSPHRASE, cold.capabilities.value.lockState)
        assertTrue(cold.unlockWithPassphrase("wrong".toCharArray()).isFailure)
        assertEquals(VaultLockState.LOCKED_PASSPHRASE, cold.capabilities.value.lockState)

        assertTrue(cold.unlockWithPassphrase("correct horse".toCharArray()).isSuccess)
        assertArrayEquals("hunter2".toByteArray(), cold.unseal(VaultAliases.PASSPHRASE, box))
    }

    @Test
    fun lockedVaultRefusesToSealOrUnseal() = runBlocking {
        val p = provider()
        var refused = false
        try {
            p.seal(VaultAliases.PASSPHRASE, "x".toByteArray())
        } catch (e: IllegalStateException) {
            refused = true
        }
        assertTrue("seal while UNINITIALIZED must refuse (no plaintext fallback)", refused)

        assertTrue(p.unlockWithPassphrase("pw".toCharArray()).isSuccess)
        val box = p.seal(VaultAliases.PASSPHRASE, "data".toByteArray())
        p.lock()
        assertEquals(VaultLockState.LOCKED_PASSPHRASE, p.capabilities.value.lockState)
        refused = false
        try {
            p.unseal(VaultAliases.PASSPHRASE, box)
        } catch (e: IllegalStateException) {
            refused = true
        }
        assertTrue("unseal while locked must refuse", refused)
    }

    @Test
    fun idleTimeoutLocksAndActivityResets() = runBlocking {
        var now = 1_000_000L
        val p = provider(now = { now }, idleMinutes = 15)
        assertTrue(p.unlockWithPassphrase("pw".toCharArray()).isSuccess)

        // 14 minutes idle: still unlocked; activity at 14m resets the clock.
        now += 14 * 60_000L
        p.recordUserActivity()
        now += 14 * 60_000L
        p.enforceIdleTimeout()
        assertEquals(VaultLockState.UNLOCKED, p.capabilities.value.lockState)
        val box = p.seal(VaultAliases.PASSPHRASE, "ok".toByteArray())
        assertArrayEquals("ok".toByteArray(), p.unseal(VaultAliases.PASSPHRASE, box))

        // Now push past 15 idle minutes: next operation locks first and refuses.
        now += 16 * 60_000L
        var refused = false
        try {
            p.seal(VaultAliases.PASSPHRASE, "late".toByteArray())
        } catch (e: IllegalStateException) {
            refused = true
        }
        assertTrue(refused)
        assertEquals(VaultLockState.LOCKED_PASSPHRASE, p.capabilities.value.lockState)
    }

    @Test
    fun idleLockDisabledAtZeroMinutes() = runBlocking {
        var now = 0L
        val p = provider(now = { now }, idleMinutes = 0)
        assertTrue(p.unlockWithPassphrase("pw".toCharArray()).isSuccess)
        now += 365L * 24 * 3600 * 1000 // a year later: never idle-locks
        p.enforceIdleTimeout()
        assertEquals(VaultLockState.UNLOCKED, p.capabilities.value.lockState)
    }

    @Test
    fun everySealUsesFreshIv() = runBlocking {
        val p = provider()
        assertTrue(p.unlockWithPassphrase("pw".toCharArray()).isSuccess)
        val a = p.seal(VaultAliases.PASSPHRASE, "same".toByteArray())
        val b = p.seal(VaultAliases.PASSPHRASE, "same".toByteArray())
        assertFalse(a.iv.contentEquals(b.iv))
        assertFalse(a.ciphertext.contentEquals(b.ciphertext))
        assertArrayEquals("same".toByteArray(), p.unseal(VaultAliases.PASSPHRASE, a))
        assertArrayEquals("same".toByteArray(), p.unseal(VaultAliases.PASSPHRASE, b))
    }

    @Test
    fun emptyPassphraseRejected() = runBlocking {
        val p = provider()
        assertTrue(p.unlockWithPassphrase(CharArray(0)).isFailure)
        assertEquals(VaultLockState.UNINITIALIZED_PASSPHRASE, p.capabilities.value.lockState)
    }

    @Test
    fun disabledSystemKeyringStaysInPassphraseModeEvenWhenPortalAvailable() {
        val secret = ByteArray(32) { (it + 1).toByte() }
        val p = DesktopMasterKeyProvider(
            stateDir = tmp.root,
            portalSecretSource = PortalSecretSource { secret.copyOf() },
            useSystemKeyringProvider = { false },
            argonParams = fastArgon,
        )
        assertEquals(VaultUnlockMode.PASSPHRASE, p.capabilities.value.mode)
        assertEquals(VaultLockState.UNINITIALIZED_PASSPHRASE, p.capabilities.value.lockState)
    }

    @Test
    fun existingPassphraseVaultPreservesModeUntilExplicitSwitchToKeyring() = runBlocking {
        val secret = ByteArray(32) { (it + 7).toByte() }
        val p1 = DesktopMasterKeyProvider(
            stateDir = tmp.root,
            portalSecretSource = noPortal,
            useSystemKeyringProvider = { true },
            argonParams = fastArgon,
        )
        assertTrue(p1.unlockWithPassphrase("pw123".toCharArray()).isSuccess)
        val saltFile = File(tmp.root, DesktopMasterKeyProvider.PASSPHRASE_FILE_NAME)
        assertTrue(saltFile.exists())

        // Even with a reachable keyring/portal, an existing vault_passphrase.bin must not be
        // silently orphaned on startup.
        val p2 = DesktopMasterKeyProvider(
            stateDir = tmp.root,
            portalSecretSource = PortalSecretSource { secret.copyOf() },
            useSystemKeyringProvider = { true },
            argonParams = fastArgon,
        )
        assertEquals(VaultUnlockMode.PASSPHRASE, p2.capabilities.value.mode)
        assertEquals(VaultLockState.LOCKED_PASSPHRASE, p2.capabilities.value.lockState)

        // After explicit migration removes vault_passphrase.bin, keyring mode activates cleanly.
        assertTrue(p2.switchToSystemKeyring())
        assertFalse(saltFile.exists())
        assertEquals(VaultUnlockMode.PORTAL_AUTO_UNLOCK, p2.capabilities.value.mode)
        assertEquals(VaultLockState.UNLOCKED, p2.capabilities.value.lockState)
    }

    @Test
    fun secretToolKeyringSourceRejectsRelativePathsAndRoundTripsViaStdin() {
        val dir = tmp.newFolder("secret-tool-test")
        val backing = dir.toPath().resolve("stored.b64")
        val argvLog = dir.toPath().resolve("argv.log")
        val stub = dir.toPath().resolve("secret-tool").also { path ->
            Files.writeString(
                path,
                """
                #!/bin/sh
                echo "$@" >> "${argvLog.toAbsolutePath()}"
                if [ "$1" = "lookup" ]; then
                  if [ -f "${backing.toAbsolutePath()}" ]; then
                    cat "${backing.toAbsolutePath()}"
                    exit 0
                  fi
                  exit 1
                fi
                if [ "$1" = "store" ]; then
                  cat > "${backing.toAbsolutePath()}"
                  exit 0
                fi
                exit 2
                """.trimIndent(),
            )
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }

        // Relative paths must fail closed (audit H4).
        val relative = SecretToolKeyringSource(executableResolver = { java.nio.file.Paths.get("secret-tool") })
        assertTrue(relative.retrieveSecret() == null)
        assertTrue(
            SecretToolKeyringSource.resolveAbsoluteExecutable(
                preferred = listOf("relative/secret-tool"),
                pathEnv = ".",
                name = "secret-tool",
            ) == null,
        )

        val source = SecretToolKeyringSource(executableResolver = { stub })
        val minted = source.retrieveSecret()
        assertTrue("expected 32-byte minted secret", minted != null && minted.size == 32)

        val argvContents = Files.readString(argvLog)
        val storedB64 = Files.readString(backing).trim()
        assertFalse("secret must NEVER be passed via argv", argvContents.contains(storedB64))

        val reloaded = source.retrieveSecret()
        assertArrayEquals(minted, reloaded)
    }
}
