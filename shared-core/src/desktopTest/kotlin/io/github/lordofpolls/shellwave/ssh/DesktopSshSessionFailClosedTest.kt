package io.github.lordofpolls.shellwave.ssh

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * H1 (tailscale_security_audit.md): a host saved with "use Tailscale" must fail closed
 * when the tailnet is down. The provider throws inside DesktopSshSession's connect try,
 * so the session becomes [DesktopSshSession.Status.Failed] carrying the Tailscale
 * message instead of silently dialing the bare hostname on the public network and
 * handing credentials to whatever answers. Hermetic: the throw runs before any socket
 * is created, so no network is touched.
 */
class DesktopSshSessionFailClosedTest {

    @Test
    fun tailscaleRouteFailsClosedWhenBackendIsDown() = runBlocking {
        val session = DesktopSshSession(
            label = "ts-down",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
            socketFactoryProvider = {
                // Mirrors Main.kt's wiring for useTailscale=true with the backend down.
                throw IllegalStateException(
                    "Tailscale is not running; start the tailnet or turn off this host's Tailscale route",
                )
            },
        )
        try {
            session.connect("tailhost.example", 22, "user", AuthMethod.Password("pw"), cols = 80, rows = 24)
            withTimeout(10_000) {
                while (true) {
                    val st = session.status.value
                    if (st is DesktopSshSession.Status.Failed) {
                        assertTrue(
                            "failure must name the Tailscale route, got: ${st.message}",
                            st.message.contains("Tailscale is not running"),
                        )
                        break
                    }
                    if (st is DesktopSshSession.Status.Connected) {
                        error("must never connect via the public network")
                    }
                    delay(50)
                }
            }
        } finally {
            session.disconnect()
        }
    }
}
