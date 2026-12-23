package io.github.lordofpolls.shellwave.core.net

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import io.github.lordofpolls.shellwave.core.crypto.DesktopMasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.PortalSecretSource
import java.io.BufferedInputStream
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * T039: [DesktopTailscaleBackend] against a fake tsbridge daemon on a real Unix socket —
 * start delegation, status/peers polling into flows, proxy credentials + socketFactory,
 * ping, forwards, and chunked-response decoding (the Go server may chunk).
 */
class DesktopTailscaleBackendTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeDaemon(
        val socketPath: Path,
        private val startDelayMs: Long = 0L,
        private val stopDelayMs: Long = 0L,
        private val statusBody: String = """{"state":"Running","selfHostname":"desktop","proxyPort":12345,"peersVersion":7}""",
    ) : AutoCloseable {
        val startBody = AtomicReference<String?>(null)
        val stopped = AtomicReference(false)
        val stopCount = AtomicInteger(0)
        val logoutCalled = AtomicReference(false)
        private val server: ServerSocketChannel =
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply {
                bind(UnixDomainSocketAddress.of(socketPath))
            }
        private val thread = Thread {
            while (server.isOpen) {
                val client = try {
                    server.accept()
                } catch (e: Exception) {
                    break
                } ?: break
                client.use {
                    val input = BufferedInputStream(Channels.newInputStream(it))
                    val out = Channels.newOutputStream(it)
                    val requestLine = readLine(input)
                    var contentLength = 0
                    while (true) {
                        val line = readLine(input)
                        if (line.isEmpty()) break
                        if (line.lowercase().startsWith("content-length:")) {
                            contentLength = line.substringAfter(':').trim().toInt()
                        }
                    }
                    val body = if (contentLength > 0) String(input.readNBytes(contentLength), Charsets.UTF_8) else ""
                    val (status, payload, chunked) = route(requestLine, body)
                    val head = "HTTP/1.1 $status\r\nContent-Type: application/json\r\n" +
                        if (chunked) "Transfer-Encoding: chunked\r\n\r\n" else "Content-Length: ${payload.toByteArray().size}\r\n\r\n"
                    out.write(head.toByteArray(Charsets.UTF_8))
                    if (chunked) {
                        val bytes = payload.toByteArray(Charsets.UTF_8)
                        out.write(("%x\r\n".format(bytes.size)).toByteArray(Charsets.UTF_8))
                        out.write(bytes)
                        out.write("\r\n0\r\n\r\n".toByteArray(Charsets.UTF_8))
                    } else {
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    }
                    out.flush()
                }
            }
        }.apply { isDaemon = true; start() }

        private fun route(requestLine: String, body: String): Triple<String, String, Boolean> {
            val path = requestLine.split(' ').getOrNull(1) ?: ""
            return when (path) {
                "/health" -> Triple("200 OK", """{"ok":true,"pid":99,"version":"v1.104.7"}""", false)
                "/start" -> {
                    // Optional stall: exercises the /start-specific IPC deadline (audit M4).
                    if (startDelayMs > 0) Thread.sleep(startDelayMs)
                    startBody.set(body)
                    Triple("200 OK", """{"ok":true}""", false)
                }
                "/stop" -> {
                    if (stopDelayMs > 0) Thread.sleep(stopDelayMs)
                    stopCount.incrementAndGet()
                    stopped.set(true)
                    Triple("200 OK", """{"ok":true}""", false)
                }
                "/logout" -> {
                    logoutCalled.set(true)
                    Triple("200 OK", """{"ok":true}""", false)
                }
                "/status" -> Triple(
                    "200 OK",
                    statusBody,
                    true, // exercise chunked decoding on the hottest path
                )
                "/proxy-auth" -> Triple("200 OK", """{"port":12345,"username":"u1","password":"p1"}""", false)
                "/peers" -> Triple(
                    "200 OK",
                    """[{"id":"n1","hostName":"nas","dnsName":"nas.tail.ts.net.","ips":["100.64.0.9"],"os":"linux","online":true,"sshHostKeys":true}]""",
                    false,
                )
                "/ping" -> Triple("200 OK", """{"ip":"100.64.0.9","nodeName":"nas","latencyMs":2.5,"direct":true}""", false)
                "/forwards/start" -> Triple("200 OK", """{"localPort":23456}""", false)
                "/forwards" -> Triple("200 OK", """[{"localPort":23456,"targetHost":"nas","targetPort":22}]""", false)
                else -> Triple("404 Not Found", """{"error":"nope"}""", false)
            }
        }

        override fun close() {
            runCatching { server.close() }
            thread.interrupt()
        }

        companion object {
            fun readLine(input: BufferedInputStream): String {
                val sb = StringBuilder()
                while (true) {
                    val b = input.read()
                    if (b < 0 || b == 10) break
                    if (b != 13) sb.append(b.toChar())
                }
                return sb.toString()
            }
        }
    }

    @Test
    fun startPollsStatusPeersAndProxyThenPingForwardStop() = runBlocking {
        val sock = tmp.root.toPath().resolve("tsbridge.sock")
        FakeDaemon(sock).use { daemon ->
            val backend = DesktopTailscaleBackend(
                stateDir = tmp.root,
                socketPath = sock,
                tsbridgeBinary = null,
            )
            try {
                val result = backend.start(
                    TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                    authKey = "tskey-test-123",
                )
                assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
                assertTrue(daemon.startBody.get()!!.contains("\"authKey\":\"tskey-test-123\""))
                assertTrue(daemon.startBody.get()!!.contains("\"hostname\":\"desktop\""))

                val status = withTimeout(5_000) { backend.status.first { it.isRunning } }
                assertEquals(12345, status.proxyPort)

                val peers = withTimeout(5_000) { backend.peers.first { it.isNotEmpty() } }
                assertEquals("nas", peers[0].hostName)
                assertEquals("100.64.0.9", peers[0].primaryAddress.removeSuffix(".").let { peers[0].ips[0] })

                val creds = backend.socksProxyCredentials()
                assertNotNull(creds)
                assertEquals(12345, creds!!.port)
                assertEquals("u1", creds.username)
                assertNotNull("socketFactory must wrap cached creds", backend.socketFactory())

                val ping = backend.pingPeer("nas")
                assertTrue(ping.isSuccess)
                assertEquals(2.5, ping.latencyMs, 0.001)
                assertEquals("100.64.0.9", ping.ip)

                val localPort = backend.startTcpForward("nas", 22).getOrThrow()
                assertEquals(23456, localPort)
                assertEquals(1, backend.forwards.value.size)
                assertEquals("nas", backend.forwards.value[0].targetHost)

                backend.stopTcpForward(localPort)
                backend.stop()
                assertTrue(daemon.stopped.get())
                assertEquals("Stopped", backend.status.value.state)
            } finally {
                backend.close()
            }
        }
    }

    /**
     * M1 + L1: an auth key supplied at start is sealed at rest with 0600 (no umask window),
     * and logout removes the sealed key along with the profile so a later start cannot
     * silently re-register the old node.
     */
    @Test
    fun logoutRemovesTheSealedAuthKey() = runBlocking {
        val sock = tmp.root.toPath().resolve("tsbridge.sock")
        FakeDaemon(sock).use { daemon ->
            // Portal-mode vault so seal()/unseal() work without a passphrase round trip.
            val master = DesktopMasterKeyProvider(
                stateDir = tmp.newFolder("vault"),
                portalSecretSource = PortalSecretSource { ByteArray(32) { it.toByte() } },
            )
            val stateDir = tmp.newFolder("tsstate")
            val backend = DesktopTailscaleBackend(
                stateDir = stateDir,
                socketPath = sock,
                tsbridgeBinary = null,
                masterKey = master,
            )
            try {
                val sealed = stateDir.toPath().resolve(DesktopTailscaleBackend.AUTH_KEY_SEALED_NAME)
                assertFalse(Files.exists(sealed))

                val result = backend.start(
                    TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                    authKey = "tskey-logout-test",
                )
                assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
                assertTrue("auth key must be sealed at start", Files.exists(sealed))
                assertEquals(
                    "sealed auth key must be 0600",
                    "rw-------",
                    PosixFilePermissions.toString(Files.getPosixFilePermissions(sealed)),
                )

                backend.logout()
                assertTrue("daemon must see /logout", daemon.logoutCalled.get())
                assertFalse("logout must delete the sealed auth key", Files.exists(sealed))
                assertEquals("Stopped", backend.status.value.state)
            } finally {
                backend.close()
            }
        }
    }

    /**
     * M4: /start gets its own 60s deadline instead of the generic 5s IPC bound — a daemon
     * that answers just past 5s (tsnet bring-up under the lifecycle lock) must still succeed;
     * with the old bound this failed as "timed out" while the start kept going.
     */
    @Test
    fun slowStartStillSucceedsWithinTheStartDeadline() = runBlocking {
        val sock = tmp.root.toPath().resolve("tsbridge.sock")
        FakeDaemon(sock, startDelayMs = 5_500L).use {
            val backend = DesktopTailscaleBackend(
                stateDir = tmp.root,
                socketPath = sock,
                tsbridgeBinary = null,
            )
            try {
                val startedAt = System.currentTimeMillis()
                val result = backend.start(
                    TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                    authKey = null,
                )
                assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
                assertTrue(
                    "start should have waited out the slow daemon",
                    System.currentTimeMillis() - startedAt >= 5_500L,
                )
            } finally {
                backend.close()
            }
        }
    }

    /** H4: relative binary candidates must never resolve against the working directory. */
    @Test
    fun resolveBinaryPathRejectsRelativeCandidates() {
        val exe = tmp.newFolder("bin").toPath().resolve("shellsurge-tsbridge").also { path ->
            Files.write(path, ByteArray(0))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }
        val bundledExe = tmp.newFolder("bundled").toPath().resolve("shellsurge-tsbridge").also { path ->
            Files.write(path, ByteArray(0))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }
        val nonExe = tmp.newFile("not-executable").toPath().also { path ->
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        }
        val pathEntry = tmp.root.toPath().resolve("bin").toString() + File.pathSeparator + "."

        // An absolute PATH entry wins; the trailing relative "." is skipped.
        assertEquals(exe, DesktopTailscaleBackend.resolveBinaryPath(envBin = null, pathEntry))
        // A PATH of only relative entries finds nothing, even if the cwd holds a planted binary.
        assertNull(DesktopTailscaleBackend.resolveBinaryPath(envBin = null, pathEnv = "."))
        // A relative env override fails closed without consulting sysProp, PATH, or bundled.
        assertNull(
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = "bin/shellsurge-tsbridge",
                pathEnv = pathEntry,
                sysPropBin = bundledExe.toString(),
                bundledCandidates = listOf(bundledExe),
            ),
        )
        // A non-executable absolute env override also fails closed without falling through.
        assertNull(
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = nonExe.toString(),
                pathEnv = pathEntry,
                sysPropBin = bundledExe.toString(),
                bundledCandidates = listOf(bundledExe),
            ),
        )
        // An absolute executable env override wins over sysProp, PATH, and bundled.
        assertEquals(
            exe,
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = exe.toString(),
                pathEnv = null,
                sysPropBin = bundledExe.toString(),
                bundledCandidates = listOf(bundledExe),
            ),
        )
        // sysPropBin (set by :desktop:run) beats PATH and bundled when envBin is absent.
        assertEquals(
            bundledExe,
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = null,
                pathEnv = pathEntry,
                sysPropBin = bundledExe.toString(),
                bundledCandidates = listOf(exe),
            ),
        )
        // Relative or non-executable sysPropBin fails closed without falling through.
        assertNull(
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = null,
                pathEnv = pathEntry,
                sysPropBin = "build/tsbridge/shellsurge-tsbridge",
                bundledCandidates = listOf(bundledExe),
            ),
        )
        assertNull(
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = null,
                pathEnv = pathEntry,
                sysPropBin = nonExe.toString(),
                bundledCandidates = listOf(bundledExe),
            ),
        )
        // Bundled candidates are checked only after env/sysProp/PATH; relative ones are ignored.
        assertEquals(
            bundledExe,
            DesktopTailscaleBackend.resolveBinaryPath(
                envBin = null,
                pathEnv = ".",
                sysPropBin = null,
                bundledCandidates = listOf(Paths.get("rel/shellsurge-tsbridge"), nonExe, bundledExe),
            ),
        )
        assertNull(DesktopTailscaleBackend.resolveBinaryPath(envBin = null, pathEnv = null))
    }

    @Test
    fun startReportsClearDiagnosticsForMissingOrFailingBinary() = runBlocking {
        val dir = tmp.newFolder("tsdiag")
        val missing = dir.toPath().resolve("does-not-exist")
        val backendMissing = DesktopTailscaleBackend(
            stateDir = dir,
            socketPath = dir.toPath().resolve("missing.sock"),
            tsbridgeBinary = missing,
        )
        try {
            val res = backendMissing.start(TailscaleConfig(enabled = true, hostname = "desktop"), authKey = null)
            assertTrue(res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("expected non-executable/missing diagnostic, got: $msg", msg.contains("not executable"))
        } finally {
            backendMissing.close()
        }

        val exitStub = dir.toPath().resolve("exit-early").also { path ->
            Files.writeString(path, "#!/bin/sh\nexit 42\n")
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }
        val backendEarly = DesktopTailscaleBackend(
            stateDir = dir,
            socketPath = dir.toPath().resolve("early.sock"),
            tsbridgeBinary = exitStub,
            daemonStartTimeoutMs = 2_000L,
        )
        try {
            val res = backendEarly.start(TailscaleConfig(enabled = true, hostname = "desktop"), authKey = null)
            assertTrue(res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("expected early-exit code 42 diagnostic, got: $msg", msg.contains("exited early with code 42"))
        } finally {
            backendEarly.close()
        }
    }

    /** L3: a relative XDG_RUNTIME_DIR is rejected in favour of the home-based socket path. */
    @Test
    fun defaultSocketPathRejectsRelativeRuntimeDir() {
        val runtime = tmp.root.toPath().toString()
        assertEquals(
            Paths.get(runtime, "app", "io.github.oreillymonitor.shellsurge", "tsbridge.sock"),
            DesktopTailscaleBackend.defaultSocketPath(runtime),
        )
        val homeFallback =
            Paths.get(System.getProperty("user.home"), ".local", "share", "shellsurge", "tsbridge.sock")
        assertEquals(homeFallback, DesktopTailscaleBackend.defaultSocketPath("relative/run"))
        assertEquals(homeFallback, DesktopTailscaleBackend.defaultSocketPath("   "))
        assertEquals(homeFallback, DesktopTailscaleBackend.defaultSocketPath(null))
    }

    @Test
    fun closePostsStopResetsFlowsAndIsIdempotent() = runBlocking {
        val sock = tmp.root.toPath().resolve("tsbridge-close.sock")
        FakeDaemon(sock).use { daemon ->
            val backend = DesktopTailscaleBackend(
                stateDir = tmp.newFolder("tsclose"),
                socketPath = sock,
                tsbridgeBinary = null,
            )
            val result = backend.start(
                TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                authKey = null,
            )
            assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
            withTimeout(5_000) { backend.status.first { it.isRunning } }
            assertNotNull(backend.socketFactory())

            backend.close()
            assertEquals("close must send /stop once", 1, daemon.stopCount.get())
            assertEquals("Stopped", backend.status.value.state)
            assertTrue(backend.peers.value.isEmpty())
            assertTrue(backend.forwards.value.isEmpty())
            assertNull(backend.socketFactory())

            // Double close (window dispose + JVM shutdown hook) must be a fast no-op.
            val start = System.currentTimeMillis()
            backend.close()
            assertTrue("second close must return immediately", System.currentTimeMillis() - start < 1_000L)
            assertEquals("second close must not re-send /stop", 1, daemon.stopCount.get())
        }
    }

    @Test
    fun closeBoundedAgainstHungStopAndKillsSpawnedDaemon() = runBlocking {
        val dir = tmp.newFolder("tshung")
        val sock = dir.toPath().resolve("tsbridge.sock")
        val pidFile = dir.toPath().resolve("daemon.pid")
        val stubBin = dir.toPath().resolve("shellsurge-tsbridge-stub").also { path ->
            Files.writeString(path, "#!/bin/sh\necho $$ > \"$pidFile\"\nexec sleep 60\n")
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }

        val daemonRef = AtomicReference<FakeDaemon?>(null)
        val daemonStarter = Thread {
            Thread.sleep(150)
            daemonRef.set(FakeDaemon(sock, stopDelayMs = 10_000L))
        }.apply { isDaemon = true; start() }

        val backend = DesktopTailscaleBackend(
            stateDir = dir,
            socketPath = sock,
            tsbridgeBinary = stubBin,
            stopTimeoutMs = 300L,
        )
        try {
            val result = backend.start(
                TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                authKey = null,
            )
            assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
            val pid = Files.readString(pidFile).trim().toLong()
            assertTrue("spawned stub daemon should be alive before close", ProcessHandle.of(pid).map { it.isAlive }.orElse(false))

            val startedAt = System.currentTimeMillis()
            backend.close()
            val elapsedMs = System.currentTimeMillis() - startedAt
            assertTrue("close must be bounded against hung /stop, took ${elapsedMs}ms", elapsedMs < 4_000L)
            assertFalse(
                "spawned daemon pid=$pid must not leak after close",
                ProcessHandle.of(pid).map { it.isAlive }.orElse(false),
            )
        } finally {
            daemonStarter.join(1_000)
            daemonRef.get()?.close()
            if (Files.exists(pidFile)) {
                val pid = Files.readString(pidFile).trim().toLongOrNull()
                pid?.let { ProcessHandle.of(it).ifPresent { ph -> ph.destroyForcibly() } }
            }
        }
    }

    @Test
    fun startFailsCleanlyWithoutLeakingSpawnedDaemon() = runBlocking {
        val dir = tmp.newFolder("tsstartfail")
        val sock = dir.toPath().resolve("never-served.sock")
        val pidFile = dir.toPath().resolve("daemon.pid")
        val stubBin = dir.toPath().resolve("shellsurge-tsbridge-stub").also { path ->
            Files.writeString(path, "#!/bin/sh\necho $$ > \"$pidFile\"\nexec sleep 60\n")
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }

        val backend = DesktopTailscaleBackend(
            stateDir = dir,
            socketPath = sock,
            tsbridgeBinary = stubBin,
            daemonStartTimeoutMs = 400L,
        )
        try {
            val result = backend.start(
                TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                authKey = null,
            )
            assertTrue("start must fail when daemon never serves /health", result.isFailure)
            assertTrue("stub daemon should have recorded its pid", Files.exists(pidFile))
            val pid = Files.readString(pidFile).trim().toLong()
            assertFalse(
                "timed-out start must shut down spawned daemon pid=$pid",
                ProcessHandle.of(pid).map { it.isAlive }.orElse(false),
            )
        } finally {
            backend.close()
            if (Files.exists(pidFile)) {
                val pid = Files.readString(pidFile).trim().toLongOrNull()
                pid?.let { ProcessHandle.of(it).ifPresent { ph -> ph.destroyForcibly() } }
            }
        }
    }

    @Test
    fun needsLoginStatusSurfacesAuthUrl() = runBlocking {
        val sock = tmp.root.toPath().resolve("tsbridge-login.sock")
        FakeDaemon(
            sock,
            statusBody = """{"state":"NeedsLogin","authUrl":"https://login.tailscale.com/a/test123"}""",
        ).use {
            val backend = DesktopTailscaleBackend(
                stateDir = tmp.newFolder("tslogin"),
                socketPath = sock,
                tsbridgeBinary = null,
            )
            try {
                val result = backend.start(
                    TailscaleConfig(enabled = true, hostname = "desktop", controlUrl = ""),
                    authKey = null,
                )
                assertTrue("start failed: ${result.exceptionOrNull()}", result.isSuccess)
                val status = withTimeout(5_000) { backend.status.first { it.needsLogin } }
                assertTrue(status.needsLogin)
                assertEquals("https://login.tailscale.com/a/test123", status.authUrl)
            } finally {
                backend.close()
            }
        }
    }
}
