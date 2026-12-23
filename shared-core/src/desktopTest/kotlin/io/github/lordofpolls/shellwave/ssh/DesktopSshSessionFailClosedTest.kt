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
        var providerCalled = false
        val session = DesktopSshSession(
            label = "unsupported-HardwareKey",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
            socketFactoryProvider = {
                providerCalled = true
                null
            },
        )
        try {
            session.connect(
                "example.invalid",
                22,
                "user",
                AuthMethod.HardwareKey(alias = "hw-1", label = "test-hw"),
                cols = 80,
                rows = 24,
            )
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

    @Test
    fun tailscaleSshFailsClosedWithoutTailscaleSocketFactory() = runBlocking {
        val session = DesktopSshSession(
            label = "ts-ssh-no-route",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
            socketFactoryProvider = { null },
        )
        try {
            session.connect("peer.tail.ts.net", 22, "root", AuthMethod.TailscaleSsh, cols = 80, rows = 24)
            withTimeout(10_000) {
                while (session.status.value !is DesktopSshSession.Status.Failed) {
                    if (session.status.value is DesktopSshSession.Status.Connected) {
                        error("Tailscale SSH must never connect without a Tailscale socket factory")
                    }
                    delay(25)
                }
            }
            val failed = session.status.value as DesktopSshSession.Status.Failed
            assertTrue(
                "expected active Tailscale route failure, got: ${failed.message}",
                failed.message.contains("Tailscale SSH requires an active Tailscale route"),
            )
        } finally {
            session.disconnect()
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

    @Test
    fun oscTitleAndClipboardCallbacksHandleNullArguments() {
        val session = DesktopSshSession(
            label = "osc-null-callbacks",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
        )
        try {
            val client = object : com.termux.terminal.TerminalSessionClient {
                override fun onTerminalCursorStateChange(state: Boolean) = Unit
                override fun getTerminalCursorStyle(): Int? = null
                override fun logError(tag: String?, message: String?) = Unit
                override fun logWarn(tag: String?, message: String?) = Unit
                override fun logInfo(tag: String?, message: String?) = Unit
                override fun logDebug(tag: String?, message: String?) = Unit
                override fun logVerbose(tag: String?, message: String?) = Unit
            }
            val emulator = com.termux.terminal.TerminalEmulator(session, 80, 24, 0, 0, 128, client)

            val sequences = "\u001B]0;tmux: shellsurge\u0007\u001B]2;bash\u0007\u001B]52;c;aGVsbG8=\u0007"
                .toByteArray(Charsets.UTF_8)
            emulator.append(sequences, sequences.size)
            assertEquals("bash", emulator.title)

            session.titleChanged(null, "first")
            session.titleChanged("first", null)
            session.titleChanged(null, null)
            session.onCopyTextToClipboard(null)
            session.write(null, 0, 0)
        } finally {
            session.disconnect()
        }
    }

    @Test
    fun resizeBeforeConnectStoresValidBoundsAndIgnoresTinySizes() {
        val session = DesktopSshSession(
            label = "pre-connect-resize",
            knownHostsFile = File.createTempFile("shellsurge-known-hosts", "").apply { deleteOnExit() },
        )
        try {
            // Below 2x2 must be ignored safely (TerminalEmulator.resize throws on < 2x2).
            session.resize(0, 0)
            session.resize(1, 1)
            // Valid pre-connect sizes must be accepted without throwing or requiring an emulator.
            session.resize(132, 42)
            assertEquals(DesktopSshSession.Status.Idle, session.status.value)
        } finally {
            session.disconnect()
        }
    }
}
