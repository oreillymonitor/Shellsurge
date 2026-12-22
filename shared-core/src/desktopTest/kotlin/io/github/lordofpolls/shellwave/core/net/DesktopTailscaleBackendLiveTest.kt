package io.github.lordofpolls.shellwave.core.net

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeNotNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Live spawn check (T040): drives the real `shellsurge-tsbridge` binary —
 * spawn → /start (interactive login begins) → status leaves Stopped → stop kills
 * the daemon via stdin EOF. Opt-in via `SHELLSURGE_TEST_TSBRIDGE_BIN` so plain CI
 * (which has no binary built) skips it:
 *
 *   go build -o /tmp/shellsurge-tsbridge ./cmd/tsbridge
 *   SHELLSURGE_TEST_TSBRIDGE_BIN=/tmp/shellsurge-tsbridge ./gradlew :shared-core:desktopTest --tests "*Live*"
 */
class DesktopTailscaleBackendLiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun spawnsRealDaemonStartsLoginAndStopsCleanly() = runBlocking {
        val bin = System.getenv("SHELLSURGE_TEST_TSBRIDGE_BIN")
        assumeNotNull(bin)
        assumeTrue(Files.isRegularFile(Paths.get(bin)))

        val sock = tmp.root.toPath().resolve("tsbridge.sock")
        val backend = DesktopTailscaleBackend(
            stateDir = tmp.root.resolve("tsstate"),
            socketPath = sock,
            tsbridgeBinary = Paths.get(bin),
        )
        try {
            val startResult = withTimeout(60_000) {
                backend.start(
                    TailscaleConfig(enabled = true, hostname = "shellsurge-test"),
                    authKey = null,
                )
            }
            assertTrue("start failed: ${startResult.exceptionOrNull()}", startResult.isSuccess)
            assertTrue("socket must exist while daemon runs", Files.exists(sock))

            // No auth key supplied: interactive login is the expected state; the auth URL
            // arrives asynchronously via the node's bus watcher, so wait for it specifically.
            val status = withTimeout(90_000) {
                backend.status.first { it.state == "NeedsLogin" && !it.authUrl.isNullOrBlank() }
            }
            assertTrue(
                "expected an authUrl for interactive sign-in, got: $status",
                status.authUrl!!.startsWith("http"),
            )

            backend.stop()
            assertEquals("Stopped", backend.status.value.state)

            // Daemon must be gone (stdin EOF -> exit -> socket unlinked) shortly after.
            val deadline = System.currentTimeMillis() + 10_000
            while (Files.exists(sock) && System.currentTimeMillis() < deadline) {
                Thread.sleep(100)
            }
            assertFalse("daemon socket still present after stop", Files.exists(sock))
        } finally {
            backend.close()
        }
    }

    private fun assumeTrue(cond: Boolean) {
        org.junit.Assume.assumeTrue(cond)
    }
}
