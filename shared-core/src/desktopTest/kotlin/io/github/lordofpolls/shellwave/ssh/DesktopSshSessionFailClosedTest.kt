package io.github.lordofpolls.shellwave.ssh

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import javax.net.SocketFactory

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
        // Exercise the exact production wiring helper from DesktopSshSession.
        val provider = DesktopSshSession.socketFactoryProviderFor(useTailscale = true) { null }
        val customFactory = SocketFactory.getDefault()
        assertSame(
            customFactory,
            DesktopSshSession.socketFactoryProviderFor(useTailscale = true) { customFactory }(),
        )
        assertNull(
            DesktopSshSession.socketFactoryProviderFor(useTailscale = false) { customFactory }(),
        )

        val session = DesktopSshSession(
            label = "ts-down",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
            socketFactoryProvider = provider,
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

    @Test
    fun unsupportedDesktopAuthMethodsFailClosedBeforeDialing() = runBlocking {
        val methods = listOf(
            AuthMethod.HardwareKey(alias = "hw-1", label = "test-hw"),
            AuthMethod.TailscaleSsh,
        )
        for (auth in methods) {
            var providerCalled = false
            val session = DesktopSshSession(
                label = "unsupported-${auth::class.simpleName}",
                knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
                socketFactoryProvider = {
                    providerCalled = true
                    null
                },
            )
            try {
                session.connect("example.invalid", 22, "user", auth, cols = 80, rows = 24)
                withTimeout(10_000) {
                    while (session.status.value !is DesktopSshSession.Status.Failed) {
                        if (session.status.value is DesktopSshSession.Status.Connected) {
                            error("unsupported auth must never connect")
                        }
                        delay(25)
                    }
                }
                val failed = session.status.value as DesktopSshSession.Status.Failed
                assertTrue(
                    "expected unavailable desktop message, got: ${failed.message}",
                    failed.message.contains("not available on desktop"),
                )
                assertTrue("must fail closed before calling socketFactoryProvider", !providerCalled)
            } finally {
                session.disconnect()
            }
        }
    }

    @Test
    fun disconnectDuringConnectPreservesDisconnectedStatusAndUnblocksPendingGate() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val accepted = mutableListOf<java.net.Socket>()
            val acceptThread = Thread {
                runCatching {
                    val sock = server.accept()
                    synchronized(accepted) { accepted += sock }
                }
            }.apply { isDaemon = true; start() }

            val gate = HostVerificationGate()
            val session = DesktopSshSession(
                label = "cancel-during-connect",
                knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
                gate = gate,
            )
            try {
                session.connect("127.0.0.1", server.localPort, "user", AuthMethod.Password("pw"), cols = 80, rows = 24)
                assertEquals(DesktopSshSession.Status.Connecting, session.status.value)

                var doubleConnectRejected = false
                try {
                    session.connect("127.0.0.1", server.localPort, "user", AuthMethod.Password("pw"))
                } catch (e: IllegalStateException) {
                    doubleConnectRejected = true
                }
                assertTrue("second connect while Connecting must fail fast", doubleConnectRejected)

                // Wait briefly so the connect attempt opens the socket (stays stuck in banner/KEX).
                acceptThread.join(2_000)

                session.disconnect()
                delay(200)
                assertEquals(
                    DesktopSshSession.Status.Disconnected("closed by user"),
                    session.status.value,
                )
                assertTrue("disconnect must leave no pending TOFU prompt", gate.pending.value.isEmpty())
                assertNotNull(session.status.value)
            } finally {
                session.disconnect()
                synchronized(accepted) { accepted.forEach { runCatching { it.close() } } }
            }
        }
    }
}
