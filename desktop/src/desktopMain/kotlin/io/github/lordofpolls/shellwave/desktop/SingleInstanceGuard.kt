package io.github.lordofpolls.shellwave.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.io.File
import java.net.ConnectException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions

/**
 * Single-instance guard + `ssh://` forwarding over a private Unix domain socket
 * (specs/001-linux-desktop-client/contracts/tsbridge-ipc.md §2, T026).
 *
 * The primary instance binds `instance.sock` (mode `0600`) under
 * `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/`. A secondary launch
 * connects, sends one JSON line `{"action":"activate","uri":…}`, waits for
 * `{"ok":true}`, and exits — the primary raises its window and, for a parseable
 * `ssh://[user@]host[:port]` URI, opens the matching saved host through the normal
 * connect path (TOFU is never bypassed). A stale socket left by a hard crash
 * (connect refused) is unlinked and rebound.
 *
 * Protocol is deliberately minimal: one line in, one line out, then close.
 */
class SingleInstanceGuard(
    private val socketPath: Path = defaultSocketPath(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {

    sealed interface AcquireResult {
        /** This process owns the socket; serve secondary launches via [startServing]. */
        data object Primary : AcquireResult

        /** Another live instance was notified; this process should exit. */
        data object SecondaryNotified : AcquireResult

        /** Could not bind and could not reach a live instance; caller may proceed unguarded. */
        data class Unguarded(val reason: String) : AcquireResult
    }

    private var serverChannel: ServerSocketChannel? = null
    private var serveJob: Job? = null

    /**
     * Tries to become the primary instance. On contention, notifies the live primary
     * with [activateUri] (null for a plain relaunch) and returns [AcquireResult.SecondaryNotified].
     */
    fun tryAcquire(activateUri: String?): AcquireResult {
        try {
            socketPath.parent?.let { Files.createDirectories(it) }
            val channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
            try {
                channel.bind(UnixDomainSocketAddress.of(socketPath))
            } catch (e: Exception) {
                channel.close()
                // Something is already bound (or stale). If a live primary answers, notify it;
                // if the socket is stale (ECONNREFUSED), unlink and bind ourselves.
                if (notifyExisting(activateUri)) return AcquireResult.SecondaryNotified
                removeStaleSocket()
                val retry = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                try {
                    retry.bind(UnixDomainSocketAddress.of(socketPath))
                } catch (e2: Exception) {
                    retry.close()
                    logger.warn("single-instance bind failed after stale cleanup: {}", e2.message)
                    return AcquireResult.Unguarded(e2.message ?: "bind failed")
                }
                serverChannel = retry
                restrictPermissions()
                return AcquireResult.Primary
            }
            serverChannel = channel
            restrictPermissions()
            return AcquireResult.Primary
        } catch (e: Exception) {
            logger.warn("single-instance guard unavailable: {}", e.message)
            return AcquireResult.Unguarded(e.message ?: "unavailable")
        }
    }

    /** Serves secondary launches until [close]; [onActivate] runs on IO — hop to Main in the caller. */
    fun startServing(onActivate: (uri: String?) -> Unit) {
        val channel = serverChannel ?: return
        serveJob = scope.launch {
            while (channel.isOpen) {
                val client = try {
                    channel.accept()
                } catch (e: Exception) {
                    break
                } ?: break
                scope.launch {
                    client.use {
                        val reader = BufferedReader(InputStreamReader(Channels.newInputStream(it), StandardCharsets.UTF_8))
                        val writer = BufferedWriter(OutputStreamWriter(Channels.newOutputStream(it), StandardCharsets.UTF_8))
                        val line = runCatching { reader.readLine() }.getOrNull()
                        val uri = parseActivateUri(line)
                        runCatching { writer.write("{\"ok\":true}\n"); writer.flush() }
                        onActivate(uri)
                    }
                }
            }
        }
    }

    /** Sends the activate line to the live primary; true if it acknowledged with `{"ok":true}`. */
    fun notifyExisting(uri: String?): Boolean = runCatching {
        SocketChannel.open(StandardProtocolFamily.UNIX).use { client ->
            client.connect(UnixDomainSocketAddress.of(socketPath))
            val writer = BufferedWriter(OutputStreamWriter(Channels.newOutputStream(client), StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(Channels.newInputStream(client), StandardCharsets.UTF_8))
            writer.write(activateLine(uri))
            writer.flush()
            val response = reader.readLine()
            response != null && response.contains("\"ok\":true")
        }
    }.onFailure { e ->
        if (e !is ConnectException) logger.debug("instance notify failed: {}", e.message)
    }.getOrDefault(false)

    fun close() {
        serveJob?.cancel()
        // Only the instance that bound the socket may unlink it. A secondary launch
        // (SecondaryNotified, or Unguarded after a failed bind) never sets serverChannel,
        // and deleting the file here would strip the live primary's socket — a third
        // launch would then bind its own and run concurrently against the same DB/state.
        val ownsSocket = serverChannel != null
        runCatching { serverChannel?.close() }
        serverChannel = null
        if (ownsSocket) {
            runCatching { Files.deleteIfExists(socketPath) }
        }
        scope.cancel()
    }

    private fun restrictPermissions() {
        runCatching {
            Files.setPosixFilePermissions(socketPath, PosixFilePermissions.fromString("rw-------"))
        }.onFailure { logger.debug("could not chmod instance.sock 0600: {}", it.message) }
    }

    private fun removeStaleSocket() {
        // Only unlink when nothing is listening: a live primary would have answered above.
        if (Files.exists(socketPath, LinkOption.NOFOLLOW_LINKS)) {
            runCatching { Files.deleteIfExists(socketPath) }
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger("SingleInstanceGuard")

        fun defaultSocketPath(): Path {
            val runtime = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
            val base = if (runtime != null) {
                Paths.get(runtime, "app", "io.github.oreillymonitor.shellsurge")
            } else {
                Paths.get(System.getProperty("user.home"), ".local", "share", "shellsurge")
            }
            return base.resolve("instance.sock")
        }

        /** `{"action":"activate","uri":"ssh://…"}` — hand-rolled JSON, no parser dependency. */
        fun activateLine(uri: String?): String {
            val uriJson = uri?.let { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" } ?: "null"
            return "{\"action\":\"activate\",\"uri\":$uriJson}\n"
        }

        /** Extracts the `uri` string from an activate line, or null. Tolerant of whitespace. */
        fun parseActivateUri(line: String?): String? {
            if (line.isNullOrBlank()) return null
            val match = Regex(""""uri"\s*:\s*(null|"((?:\\.|[^"\\])*)")""").find(line) ?: return null
            val raw = match.groupValues[2]
            if (raw.isEmpty() && match.groupValues[1] == "null") return null
            return raw.replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\")
        }

        /**
         * Parses `ssh://[user@]host[:port]` per the IPC contract. Returns null for anything
         * that does not parse cleanly (never throws, never bypasses TOFU downstream).
         */
        fun parseSshUri(uri: String?): SshUriTarget? {
            if (uri.isNullOrBlank() || !uri.startsWith("ssh://")) return null
            val rest = uri.removePrefix("ssh://").substringBefore('?').substringBefore('#').trimEnd('/')
            if (rest.isEmpty()) return null
            val (userInfo, hostPort) = if ('@' in rest) {
                val idx = rest.lastIndexOf('@')
                rest.substring(0, idx) to rest.substring(idx + 1)
            } else {
                null to rest
            }
            if (hostPort.isEmpty()) return null
            val atBracket = hostPort.startsWith('[')
            val host: String
            val port: Int
            if (atBracket) {
                val close = hostPort.indexOf(']')
                if (close < 0) return null
                host = hostPort.substring(1, close)
                val tail = hostPort.substring(close + 1)
                port = when {
                    tail.isEmpty() -> 22
                    tail.startsWith(':') -> tail.substring(1).toIntOrNull() ?: return null
                    else -> return null
                }
            } else {
                val colon = hostPort.lastIndexOf(':')
                if (colon >= 0) {
                    host = hostPort.substring(0, colon)
                    port = hostPort.substring(colon + 1).toIntOrNull() ?: return null
                } else {
                    host = hostPort
                    port = 22
                }
            }
            if (host.isBlank() || port !in 1..65535) return null
            val user = userInfo?.substringBefore(':')?.takeIf { it.isNotBlank() }
            return SshUriTarget(host = host, port = port, username = user)
        }
    }

    data class SshUriTarget(val host: String, val port: Int, val username: String?)
}
