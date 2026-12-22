package io.github.lordofpolls.shellwave.ssh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.common.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference

private val KEY_BLOB_1 = "ssh-ed25519-key-blob-1".toByteArray()
private val KEY_BLOB_2 = "ssh-rsa-key-blob-2".toByteArray()

/**
 * T029: host-agent framing against a fake agent server, and TOFU known_hosts
 * persistence/revocation through the shared [TofuKnownHostsVerifier].
 */
class DesktopAuthSecurityTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // --- Fake OpenSSH agent ---------------------------------------------------

    private fun sshString(bytes: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + bytes.size).putInt(bytes.size).put(bytes).array()

    private inner class FakeAgent(private val dir: File) : AutoCloseable {
        val path = dir.toPath().resolve("agent.sock")
        val lastSignRequest = AtomicReference<Triple<ByteArray, ByteArray, Int>?>(null)
        private val server: ServerSocketChannel =
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply {
                bind(UnixDomainSocketAddress.of(path))
            }
        private val thread = Thread {
            while (!server.isOpen) break
            while (server.isOpen) {
                val client = try {
                    server.accept()
                } catch (e: Exception) {
                    break
                } ?: break
                client.use {
                    val input = Channels.newInputStream(it)
                    val out = Channels.newOutputStream(it)
                    val payload = DesktopSshAgentProvider.readFrame(input)
                    when (payload[0]) {
                        DesktopSshAgentProvider.AGENT_REQUEST_IDENTITIES -> {
                            val body = ByteBuffer.allocate(1 + 4)
                                .put(DesktopSshAgentProvider.AGENT_IDENTITIES_ANSWER)
                                .putInt(2)
                                .array() +
                                sshString(KEY_BLOB_1) + sshString("alice@example".toByteArray()) +
                                sshString(KEY_BLOB_2) + sshString("".toByteArray())
                            DesktopSshAgentProvider.writeFrame(out, body)
                        }
                        DesktopSshAgentProvider.AGENT_SIGN_REQUEST -> {
                            val buf = ByteBuffer.wrap(payload, 1, payload.size - 1)
                            fun readStr(): ByteArray {
                                val len = buf.int
                                return ByteArray(len).also { buf.get(it) }
                            }
                            val blob = readStr()
                            val data = readStr()
                            val flags = buf.int
                            lastSignRequest.set(Triple(blob, data, flags))
                            val sigBlob = "ssh-ed25519".toByteArray() + byteArrayOf(0) + "fakesig".toByteArray()
                            val body = byteArrayOf(DesktopSshAgentProvider.AGENT_SIGN_RESPONSE) + sshString(sigBlob)
                            DesktopSshAgentProvider.writeFrame(out, body)
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            runCatching { server.close() }
            thread.interrupt()
        }

    }

    @Test
    fun agentListsIdentitiesAndSignsWithCapturedRequest() {
        FakeAgent(tmp.root).use { agent ->
            val provider = DesktopSshAgentProvider(socketPathProvider = { agent.path })

            assertTrue(provider.isAvailable())
            val identities = provider.listIdentities()
            assertEquals(2, identities.size)
            assertArrayEquals(KEY_BLOB_1, identities[0].blob)
            assertEquals("alice@example", identities[0].comment)
            assertArrayEquals(KEY_BLOB_2, identities[1].blob)

            val sig = provider.signForKey("ssh-rsaXXXX".toByteArray().let { rsaBlob() }, "data-to-sign".toByteArray())
            val expectedSig = "ssh-ed25519".toByteArray() + byteArrayOf(0) + "fakesig".toByteArray()
            assertArrayEquals(expectedSig, sig)

            val captured = agent.lastSignRequest.get()
            assertTrue(captured != null)
            assertArrayEquals(rsaBlob(), captured!!.first)
            assertArrayEquals("data-to-sign".toByteArray(), captured.second)
            assertEquals(DesktopSshAgentProvider.RSA_SHA2_256, captured.third)
        }
    }

    private fun rsaBlob(): ByteArray =
        sshString("ssh-rsa".toByteArray()) + sshString(byteArrayOf(1, 2, 3))

    @Test
    fun agentUnavailableWithoutSocket() {
        val provider = DesktopSshAgentProvider(
            socketPathProvider = { tmp.root.toPath().resolve("does-not-exist.sock") }
        )
        assertFalse(provider.isAvailable())
        assertTrue(provider.listIdentities().isEmpty())
        val noEnv = DesktopSshAgentProvider(socketPathProvider = { null })
        assertFalse(noEnv.isAvailable())
    }

    // --- TOFU known_hosts persistence / revocation ---------------------------

    private fun rsaKeyPair(): java.security.KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun blobB64(key: PublicKey): String =
        Base64.getEncoder().encodeToString(Buffer.PlainBuffer().putPublicKey(key).compactData)

    @Test
    fun tofuPersistsFirstUseKeyAndRevokesOnChange() = runBlocking {
        val knownHosts = File(tmp.root, "known_hosts").apply { createNewFile() }
        val gate = HostVerificationGate()
        val collector = launch(Dispatchers.Default) {
            gate.pending.collect { requests -> requests.values.forEach { it.decide(true) } }
        }
        try {
            val keyA = rsaKeyPair().public
            val keyB = rsaKeyPair().public

            val v1 = TofuKnownHostsVerifier(knownHosts, gate, sessionId = 1, sessionLabel = "t")
            assertTrue(v1.verify("example.com", 22, keyA)) // unverifiable -> TOFU prompt -> persist
            assertTrue(knownHosts.readText().contains(blobB64(keyA)))
            assertTrue(v1.verify("example.com", 22, keyA))

            // Key rotation: changed-key path accepts B and revokes A for this host+type.
            val v2 = TofuKnownHostsVerifier(knownHosts, gate, sessionId = 1, sessionLabel = "t")
            assertTrue(v2.verify("example.com", 22, keyB)) // changed -> block prompt -> accept + revoke A
            val lines = knownHosts.readLines().filter { "example.com" in it }
            assertEquals(1, lines.size)
            assertTrue(lines[0].contains(blobB64(keyB)))
            assertFalse(lines[0].contains(blobB64(keyA)))
            assertTrue(v2.verify("example.com", 22, keyB))

            assertEquals(sha256Fingerprint(keyB), sha256Fingerprint(keyB)) // sanity: stable
            assertTrue(sha256Fingerprint(keyA).startsWith("SHA256:"))
        } finally {
            collector.cancel()
        }
    }
}
