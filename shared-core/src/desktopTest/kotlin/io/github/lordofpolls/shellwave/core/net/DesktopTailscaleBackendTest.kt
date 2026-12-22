package io.github.lordofpolls.shellwave.core.net

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference

/**
 * T039: [DesktopTailscaleBackend] against a fake tsbridge daemon on a real Unix socket —
 * start delegation, status/peers polling into flows, proxy credentials + socketFactory,
 * ping, forwards, and chunked-response decoding (the Go server may chunk).
 */
class DesktopTailscaleBackendTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeDaemon(val socketPath: Path) : AutoCloseable {
        val startBody = AtomicReference<String?>(null)
        val stopped = AtomicReference(false)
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
                    startBody.set(body)
                    Triple("200 OK", """{"ok":true}""", false)
                }
                "/stop" -> {
                    stopped.set(true)
                    Triple("200 OK", """{"ok":true}""", false)
                }
                "/status" -> Triple(
                    "200 OK",
                    """{"state":"Running","selfHostname":"desktop","proxyPort":12345,"peersVersion":7}""",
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
}
