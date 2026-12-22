package io.github.lordofpolls.shellwave.ssh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File

/**
 * Live end-to-end check of [DesktopSshSession] against a throwaway local sshd:
 * connect (publickey + TOFU auto-accept in-test) -> PTY shell -> emulator transcript.
 * Opt-in: set `SHELLSURGE_TEST_SSH_KEY` to a private key whose public half is authorized
 * on 127.0.0.1:22222; skipped otherwise so plain CI stays hermetic.
 */
class DesktopSshSessionIntegrationTest {

    @Test
    fun connectsRunsCommandAndResizes() = runBlocking {
        val keyPath = System.getenv("SHELLSURGE_TEST_SSH_KEY")
        assumeNotNull(keyPath)
        val pem = File(keyPath!!).readText()
        val user = System.getProperty("user.name")

        val knownHosts = File.createTempFile("shellsurge-test-known-hosts", "").apply { deleteOnExit() }
        val session = DesktopSshSession(label = "test-session", knownHostsFile = knownHosts)

        // In-test auto-trust: exercises the TOFU gate plumbing without a human dialog.
        val collector = launch(Dispatchers.Default) {
            session.gate.pending.collect { requests ->
                requests.values.forEach { it.decide(true) }
            }
        }

        try {
            session.connect("127.0.0.1", 22222, user, AuthMethod.PrivateKey(pem, passphrase = null), cols = 80, rows = 24)
            withTimeout(20_000) {
                while (session.status.value !is DesktopSshSession.Status.Connected) {
                    val st = session.status.value
                    if (st is DesktopSshSession.Status.Failed) error("connect failed: ${st.message}")
                    delay(100)
                }
            }
            val emulator = withTimeout(10_000) {
                while (session.emulator == null) delay(100)
                session.emulator!!
            }

            val marker = "SHELLSURGE_DESKTOP_MARKER_42"
            withContext(Dispatchers.Main) {
                session.writeInput("echo $marker\n".toByteArray(Charsets.UTF_8))
            }
            withTimeout(20_000) {
                while (true) {
                    val text = withContext(Dispatchers.Main) { emulator.screen.getTranscriptText() }
                    if (marker in text) break
                    delay(150)
                }
            }

            session.resize(40, 10)
            withTimeout(10_000) {
                while (withContext(Dispatchers.Main) { emulator.mColumns } != 40) delay(100)
            }
            assertEquals(40, withContext(Dispatchers.Main) { emulator.mColumns })
            assertTrue("TOFU should persist known_hosts", knownHosts.readText().contains("127.0.0.1"))
        } finally {
            collector.cancel()
            session.disconnect()
        }
    }
}
