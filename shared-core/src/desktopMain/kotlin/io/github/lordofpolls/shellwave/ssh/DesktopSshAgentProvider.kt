package io.github.lordofpolls.shellwave.ssh

import org.slf4j.LoggerFactory
import java.io.InputStream
import java.io.OutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Host `ssh-agent` client over `$SSH_AUTH_SOCK` (T033, contracts §6): speaks the OpenSSH
 * agent protocol (length-framed messages) on a Unix domain socket, so keys held by the
 * desktop agent — including hardware tokens — can authenticate without this app ever
 * reading private key material from disk. Under Flatpak the socket arrives via the narrow
 * `--socket=ssh-auth` permission; outside it, any `SSH_AUTH_SOCK` works.
 *
 * Protocol (OpenSSH `ssh-agent`): request identities = type 11 → identities answer type 12
 * (uint32 count, then per key: string wire-blob + string comment); sign request = type 13
 * (string key blob, string data, uint32 flags) → sign answer type 14 (string signature blob).
 * RSA SHA-2 is negotiated with flags 2 (SHA-256) / 4 (SHA-512) per key type in [signForKey].
 */
class DesktopSshAgentProvider(
    private val socketPathProvider: () -> Path? = { defaultSocketPath() },
    private val connectTimeoutMs: Int = 2_000,
) : HostSshAgentProvider {

    override fun isAvailable(): Boolean {
        val path = socketPathProvider() ?: return false
        // A Unix socket file reports as "other" (not regular/dir/link) in basic attributes.
        return runCatching {
            Files.exists(path) &&
                Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java).isOther
        }.getOrDefault(false)
    }

    override fun listIdentities(): List<AgentPublicKey> {
        val path = socketPathProvider() ?: return emptyList()
        return runCatching {
            connect(path).use { socket ->
                val out = Channels.newOutputStream(socket)
                val input = Channels.newInputStream(socket)
                writeFrame(out, byteArrayOf(AGENT_REQUEST_IDENTITIES))
                val response = readFrame(input)
                parseIdentities(response)
            }
        }.onFailure { logger.debug("agent listIdentities failed: {}", it.message) }
            .getOrDefault(emptyList())
    }

    override fun sign(publicKeyBlob: ByteArray, data: ByteArray, flags: Int): ByteArray {
        val path = socketPathProvider() ?: error("SSH_AUTH_SOCK is not set")
        return connect(path).use { socket ->
            val out = Channels.newOutputStream(socket)
            val input = Channels.newInputStream(socket)
            val payload = ByteBuffer.allocate(1 + 4 + publicKeyBlob.size + 4 + data.size + 4).apply {
                put(AGENT_SIGN_REQUEST)
                putString(publicKeyBlob)
                putString(data)
                putInt(flags)
            }.array()
            writeFrame(out, payload)
            val response = readFrame(input)
            parseSignResponse(response)
        }
    }

    /**
     * Signs choosing RSA SHA-2 flags from the key type encoded in [publicKeyBlob]
     * (ssh-ed25519/ecdsa ignore flags; RSA defaults to SHA-256, falling back to SHA-1
     * only if a server later rejects — sshj negotiates that layer above us).
     */
    fun signForKey(publicKeyBlob: ByteArray, data: ByteArray): ByteArray {
        val type = readSshString(publicKeyBlob, offset = 0)?.let { String(it, Charsets.UTF_8) } ?: ""
        val flags = when (type) {
            "ssh-rsa" -> RSA_SHA2_256
            else -> 0
        }
        return sign(publicKeyBlob, data, flags)
    }

    private fun connect(path: Path): java.nio.channels.SocketChannel {
        val channel = java.nio.channels.SocketChannel.open(StandardProtocolFamily.UNIX)
        channel.connect(UnixDomainSocketAddress.of(path))
        return channel
    }

    companion object {
        const val AGENT_REQUEST_IDENTITIES: Byte = 11
        const val AGENT_IDENTITIES_ANSWER: Byte = 12
        const val AGENT_SIGN_REQUEST: Byte = 13
        const val AGENT_SIGN_RESPONSE: Byte = 14

        const val RSA_SHA2_256 = 2
        const val RSA_SHA2_512 = 4

        private const val MAX_FRAME_BYTES = 256 * 1024

        private val logger = LoggerFactory.getLogger("DesktopSshAgentProvider")

        fun defaultSocketPath(): Path? =
            System.getenv("SSH_AUTH_SOCK")?.takeIf { it.isNotBlank() }?.let { Paths.get(it) }

        internal fun writeFrame(out: OutputStream, payload: ByteArray) {
            val header = ByteBuffer.allocate(4).putInt(payload.size).array()
            out.write(header)
            out.write(payload)
            out.flush()
        }

        internal fun readFrame(input: InputStream): ByteArray {
            val header = input.readNBytes(4)
            require(header.size == 4) { "agent frame truncated (header)" }
            val length = ByteBuffer.wrap(header).int
            require(length in 1..MAX_FRAME_BYTES) { "agent frame length out of range: $length" }
            val payload = input.readNBytes(length)
            require(payload.size == length) { "agent frame truncated (payload)" }
            return payload
        }

        internal fun parseIdentities(response: ByteArray): List<AgentPublicKey> {
            require(response.isNotEmpty() && response[0] == AGENT_IDENTITIES_ANSWER) {
                "not an identities answer"
            }
            val buffer = ByteBuffer.wrap(response, 1, response.size - 1)
            require(buffer.remaining() >= 4) { "identities answer truncated" }
            val count = buffer.int
            require(count in 0..1024) { "implausible identity count: $count" }
            return List(count) {
                val blob = readString(buffer) ?: error("identities answer truncated (blob)")
                val comment = readString(buffer)?.let { String(it, Charsets.UTF_8) } ?: ""
                AgentPublicKey(blob = blob, comment = comment)
            }
        }

        internal fun parseSignResponse(response: ByteArray): ByteArray {
            require(response.isNotEmpty() && response[0] == AGENT_SIGN_RESPONSE) {
                "not a sign response"
            }
            val buffer = ByteBuffer.wrap(response, 1, response.size - 1)
            return readString(buffer) ?: error("sign response truncated")
        }

        internal fun readSshString(bytes: ByteArray, offset: Int): ByteArray? {
            if (bytes.size - offset < 4) return null
            val len = ByteBuffer.wrap(bytes, offset, 4).int
            if (len < 0 || offset + 4 + len > bytes.size) return null
            return bytes.copyOfRange(offset + 4, offset + 4 + len)
        }

        private fun readString(buffer: ByteBuffer): ByteArray? {
            if (buffer.remaining() < 4) return null
            val len = buffer.int
            if (len < 0 || len > buffer.remaining()) return null
            return ByteArray(len).also { buffer.get(it) }
        }

        private fun ByteBuffer.putString(bytes: ByteArray) {
            putInt(bytes.size)
            put(bytes)
        }
    }
}
