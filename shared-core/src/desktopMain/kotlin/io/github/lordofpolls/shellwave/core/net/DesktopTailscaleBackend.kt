package io.github.lordofpolls.shellwave.core.net

import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * [TailscaleBackend] over the native `shellsurge-tsbridge` daemon (T039): spawns the Go
 * binary with an open stdin pipe (EOF = orphan-prevention shutdown, contracts §1), then
 * drives it over HTTP on a private Unix socket with a minimal hand-rolled client (the JDK
 * HttpClient has no Unix-socket transport). Status/peers/forwards are polled and exposed
 * as flows; an auth key supplied at [start] is sealed via [masterKey] to
 * `tailscale_auth_key.sealed` (0600) so later launches need no re-entry.
 *
 * If a healthy daemon already answers on [socketPath] (e.g. one started by init), it is
 * reused instead of spawning a second.
 */
class DesktopTailscaleBackend(
    private val stateDir: File,
    private val socketPath: Path = defaultSocketPath(),
    private val tsbridgeBinary: Path? = null,
    private val masterKey: MasterKeyProvider? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val stopTimeoutMs: Long = STOP_TIMEOUT_MS,
    private val daemonStartTimeoutMs: Long = DAEMON_START_TIMEOUT_MS,
) : TailscaleBackend {

    private val _status = MutableStateFlow(BackendTailscaleStatus())
    override val status: StateFlow<BackendTailscaleStatus> = _status.asStateFlow()

    private val _peers = MutableStateFlow<List<BackendTailscalePeer>>(emptyList())
    override val peers: StateFlow<List<BackendTailscalePeer>> = _peers.asStateFlow()

    private val _forwards = MutableStateFlow<List<BackendForward>>(emptyList())
    override val forwards: StateFlow<List<BackendForward>> = _forwards.asStateFlow()

    @Volatile private var credentialsCache: SocksProxyCredentials? = null
    @Volatile private var daemonProcess: Process? = null
    private var pollJob: Job? = null
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    private val authKeySealedFile: File = stateDir.resolve(AUTH_KEY_SEALED_NAME)

    /**
     * Every UDS exchange runs here with a hard wall-clock bound. A Unix `SocketChannel` has no
     * `SO_TIMEOUT`, and a daemon that hangs (or a socket file pointing at nothing that accepts)
     * would otherwise block [health], [stop] and the 1s poll forever - AUDIT_REPORT.md C-10.
     */
    private val ipcExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tsbridge-ipc").apply { isDaemon = true }
    }

    override suspend fun start(config: TailscaleConfig, authKey: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                stateDir.mkdirs()
                runCatching {
                    Files.setPosixFilePermissions(stateDir.toPath(), PosixFilePermissions.fromString("rwx------"))
                }
                val effectiveAuthKey = authKey?.takeIf { it.isNotBlank() } ?: loadSealedAuthKey()
                if (!authKey.isNullOrBlank()) sealAuthKey(authKey)

                val daemonError = ensureDaemon()
                if (daemonError != null) error(daemonError)
                val response = udsRequest(
                    "POST", "/start",
                    jsonBody(
                        "stateDir" to stateDir.absolutePath,
                        "hostname" to config.hostname,
                        "authKey" to (effectiveAuthKey ?: ""),
                        "controlUrl" to config.controlUrl,
                    ),
                    // Start holds the daemon's lifecycle lock across tsnet bring-up; the
                    // generic 5s IPC bound would report "timed out" for a start that is
                    // still succeeding, and the retry would cancel it mid-flight (audit M4).
                    timeoutMs = START_TIMEOUT_MS,
                )
                check(response.status in 200..299) { "tsbridge /start failed (${response.status}): ${response.body}" }
                startPolling()
                refreshOnce()
            }
        }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        pollJob?.cancel()
        pollJob = null
        runCatching { udsRequest("POST", "/stop") }
        shutdownDaemonProcess()
        resetFlows()
    }
    override suspend fun logout() = withContext(Dispatchers.IO) {
        pollJob?.cancel()
        pollJob = null
        val remote = runCatching { udsRequest("POST", "/logout") }
        shutdownDaemonProcess()
        // The sealed key is a reusable credential: drop it with the profile so a later
        // start cannot silently re-register the old node (audit M1).
        runCatching { Files.deleteIfExists(authKeySealedFile.toPath()) }
        resetFlows()
        remote.onFailure { logger.warn("tsbridge logout failed: {}", it.message) }
        Unit
    }

    override suspend fun pingPeer(target: String): BackendPingResult = withContext(Dispatchers.IO) {
        runCatching {
            val response = udsRequest("POST", "/ping", jsonBody("target" to target))
            parsePing(response.body)
        }.getOrElse { e -> BackendPingResult(error = e.message ?: "ping failed") }
    }

    override suspend fun startTcpForward(targetHost: String, targetPort: Int): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val response = udsRequest(
                    "POST", "/forwards/start",
                    jsonBody("targetHost" to targetHost, "targetPort" to targetPort),
                )
                check(response.status in 200..299) { "forward start failed (${response.status}): ${response.body}" }
                val port = parseJson(response.body).optInt("localPort")
                check(port != null && port > 0) { "forward start returned no localPort: ${response.body}" }
                refreshForwards()
                port
            }
        }

    override suspend fun stopTcpForward(localPort: Int) {
        withContext(Dispatchers.IO) {
            runCatching { udsRequest("POST", "/forwards/stop", jsonBody("localPort" to localPort)) }
            refreshForwards()
        }
    }

    override suspend fun socksProxyCredentials(): SocksProxyCredentials? =
        withContext(Dispatchers.IO) {
            credentialsCache ?: refreshProxyAuth()
        }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        runCatching { refreshOnce() }
        Unit
    }

    suspend fun refreshPeers() = refresh()

    override fun socketFactory(): SocketFactory? {
        val creds = credentialsCache ?: return null
        if (creds.port <= 0) return null
        return TailscaleSocketFactory(
            proxyHost = creds.host,
            proxyPort = creds.port,
            username = creds.username,
            password = creds.password,
        )
    }

    /**
     * App-exit path (also the JVM shutdown hook): stop the node, kill the daemon, and release
     * the polling scope. Bounded - a shutdown hook must never hang the exit - and safe to call
     * twice (window dispose then hook): every step is idempotent.
     */
    fun close() {
        val hadActivity = pollJob != null || daemonProcess != null || _status.value.isActive
        pollJob?.cancel()
        pollJob = null
        if (!closed.compareAndSet(false, true)) {
            shutdownDaemonProcess()
            return
        }
        if (hadActivity) {
            // Runs on its own thread: [scope] is cancelled below and must not carry the stop request,
            // and a daemon that never answers must not block exit past the join.
            val stopper = Thread({
                runCatching { udsRequest("POST", "/stop", timeoutMs = stopTimeoutMs) }
            }, "tsbridge-stop").apply { isDaemon = true }
            stopper.start()
            runCatching { stopper.join(stopTimeoutMs + 500L) }
        }
        ipcExecutor.shutdownNow()
        shutdownDaemonProcess()
        resetFlows()
        scope.cancel()
    }

    // --- daemon lifecycle -----------------------------------------------------

    private fun ensureDaemon(): String? {
        if (health()) return null
        val binary = tsbridgeBinary ?: resolveBinaryPath() ?: run {
            val envOverride = System.getenv("SHELLSURGE_TSBRIDGE_BIN")?.takeIf { it.isNotBlank() }
            val sysPropOverride = System.getProperty(TSBRIDGE_BIN_PROPERTY)?.takeIf { it.isNotBlank() }
            val msg = when {
                envOverride != null ->
                    "SHELLSURGE_TSBRIDGE_BIN is not an absolute executable file: $envOverride"
                sysPropOverride != null ->
                    "$TSBRIDGE_BIN_PROPERTY is not an absolute executable file: $sysPropOverride"
                else ->
                    "shellsurge-tsbridge binary not found (run via :desktop:run, install on PATH, or set SHELLSURGE_TSBRIDGE_BIN)"
            }
            logger.warn(msg)
            return msg
        }
        if (!Files.isExecutable(binary)) {
            val msg = "shellsurge-tsbridge binary is not executable: $binary"
            logger.warn(msg)
            return msg
        }
        socketPath.parent?.let { runCatching { Files.createDirectories(it) } }
        val process = try {
            ProcessBuilder(binary.toString(), "--socket", socketPath.toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .start()
        } catch (e: IOException) {
            val msg = "Failed to spawn shellsurge-tsbridge ($binary): ${e.message ?: e.javaClass.simpleName}"
            logger.warn(msg)
            return msg
        }
        synchronized(this) { daemonProcess = process }
        logger.info("spawned shellsurge-tsbridge pid={}", process.pid())
        val deadline = System.currentTimeMillis() + daemonStartTimeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (health()) return null
            if (!process.isAlive) {
                val code = process.exitValue()
                val msg = "shellsurge-tsbridge exited early with code $code ($binary)"
                logger.warn(msg)
                return msg
            }
            Thread.sleep(100)
        }
        val msg = "shellsurge-tsbridge did not become healthy within ${daemonStartTimeoutMs}ms ($binary)"
        logger.warn(msg)
        shutdownDaemonProcess()
        return msg
    }

    private fun shutdownDaemonProcess() {
        val process = synchronized(this) {
            val p = daemonProcess
            daemonProcess = null
            p
        } ?: return
        runCatching { process.outputStream.close() } // stdin EOF -> daemon exits itself
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            process.waitFor(2, TimeUnit.SECONDS)
        }
    }

    private fun health(): Boolean = runCatching {
        udsRequest("GET", "/health").status in 200..299
    }.getOrDefault(false)

    // --- polling ---------------------------------------------------------------

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (currentCoroutineContext().isActive) {
                runCatching { refreshOnce() }
                    .onFailure { logger.debug("tsbridge poll failed: {}", it.message) }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun refreshOnce() {
        val statusResponse = udsRequest("GET", "/status")
        if (statusResponse.status !in 200..299) return
        val previous = _status.value
        val parsed = parseStatus(statusResponse.body)
        _status.value = parsed
        if (parsed.proxyPort > 0 && credentialsCache?.port != parsed.proxyPort) {
            refreshProxyAuth()
        }
        if (parsed.peersVersion != previous.peersVersion ||
            parsed.state != previous.state ||
            _peers.value.isEmpty()
        ) {
            runCatching {
                val peersResponse = udsRequest("GET", "/peers")
                if (peersResponse.status in 200..299) {
                    _peers.value = parsePeers(peersResponse.body)
                }
            }
            refreshForwards()
        }
    }

    private fun refreshProxyAuth(): SocksProxyCredentials? {
        val response = runCatching { udsRequest("GET", "/proxy-auth") }.getOrNull() ?: return null
        if (response.status !in 200..299) return null
        val obj = parseJson(response.body)
        val port = obj.optInt("port") ?: return null
        val creds = SocksProxyCredentials(
            port = port,
            username = obj.optString("username") ?: "",
            password = obj.optString("password") ?: "",
        )
        credentialsCache = creds
        return creds
    }

    private fun refreshForwards() {
        runCatching {
            val response = udsRequest("GET", "/forwards")
            if (response.status in 200..299) {
                _forwards.value = parseForwards(response.body)
            }
        }
    }

    private fun resetFlows() {
        _status.value = BackendTailscaleStatus()
        _peers.value = emptyList()
        _forwards.value = emptyList()
        credentialsCache = null
    }

    // --- sealed auth key ---------------------------------------------------------

    private suspend fun sealAuthKey(authKey: String) {
        val master = masterKey ?: return
        val box = master.seal(AUTH_KEY_ALIAS, authKey.toByteArray(Charsets.UTF_8))
        stateDir.mkdirs()
        val tmp = stateDir.toPath().resolve("$AUTH_KEY_SEALED_NAME.tmp")
        Files.deleteIfExists(tmp)
        // Create with 0600 at the syscall, not chmod-after-write: a umask race would
        // otherwise leave the ciphertext world-readable until the chmod lands (audit L1).
        Files.createFile(
            tmp,
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
        Files.write(tmp, box.iv + box.ciphertext)
        if (!tmp.toFile().renameTo(authKeySealedFile)) {
            Files.copy(tmp, authKeySealedFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.delete(tmp)
        }
    }

    private suspend fun loadSealedAuthKey(): String? {
        val master = masterKey ?: return null
        if (!authKeySealedFile.exists()) return null
        return runCatching {
            val raw = authKeySealedFile.readBytes()
            require(raw.size > AUTH_KEY_IV_BYTES) { "corrupt sealed auth key" }
            val box = SealedBox(
                iv = raw.copyOfRange(0, AUTH_KEY_IV_BYTES),
                ciphertext = raw.copyOfRange(AUTH_KEY_IV_BYTES, raw.size),
            )
            master.unseal(AUTH_KEY_ALIAS, box).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    // --- minimal HTTP-over-UDS client -------------------------------------------

    private data class HttpResponse(val status: Int, val body: String)

    private fun udsRequest(
        method: String,
        path: String,
        body: String? = null,
        timeoutMs: Long = IPC_TIMEOUT_MS,
    ): HttpResponse {
        val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
        val future = try {
            ipcExecutor.submit(java.util.concurrent.Callable {
                channel.use {
                    // NB: SocketChannel.socket() (legacy SO_TIMEOUT) is unsupported for Unix
                    // channels; the timeout is enforced by the future + channel close below.
                    channel.connect(UnixDomainSocketAddress.of(socketPath))
                    val out: OutputStream = Channels.newOutputStream(channel)
                    val input = Channels.newInputStream(channel)
                    val bodyBytes = body?.toByteArray(Charsets.UTF_8)
                    val head = buildString {
                        append("$method $path HTTP/1.1\r\n")
                        append("Host: unix\r\n")
                        append("Content-Type: application/json\r\n")
                        append("Content-Length: ${bodyBytes?.size ?: 0}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(head.toByteArray(Charsets.UTF_8))
                    if (bodyBytes != null) out.write(bodyBytes)
                    out.flush()
                    readHttpResponse(input)
                }
            })
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // Executor already shut down (close() raced us): the callable never runs, so
            // the channel must be closed here or it leaks (audit L2).
            runCatching { channel.close() }
            throw e
        }
        try {
            return future.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            // Closing the channel is what actually unblocks a reader stuck in the poll loop.
            runCatching { channel.close() }
            future.cancel(true)
            throw IOException("tsbridge $method $path timed out after ${timeoutMs}ms")
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    private class ByteReader(private val input: InputStream) {
        private val buffer = ByteArray(8192)
        private var pos = 0
        private var limit = 0

        fun read(): Int {
            if (pos >= limit) {
                limit = input.read(buffer)
                pos = 0
                if (limit < 0) return -1
            }
            return buffer[pos++].toInt() and 0xFF
        }

        fun readN(n: Int): ByteArray {
            val out = ByteArray(n)
            var read = 0
            while (read < n) {
                val b = read()
                if (b < 0) break
                out[read++] = b.toByte()
            }
            return if (read == n) out else out.copyOf(read)
        }
    }

    private fun readHttpResponse(input: InputStream): HttpResponse {
        val reader = ByteReader(input)
        val headerBytes = mutableListOf<Byte>()
        var matched = 0
        val terminator = byteArrayOf(13, 10, 13, 10)
        while (matched < 4) {
            val b = reader.read()
            check(b >= 0) { "tsbridge response truncated (headers)" }
            headerBytes += b.toByte()
            matched = if (b == terminator[matched].toInt()) matched + 1 else if (b == 13) 1 else 0
        }
        val headerText = headerBytes.toByteArray().toString(Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        val status = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull()
            ?: error("bad tsbridge status line: ${lines.firstOrNull()}")
        val headers = lines.drop(1).mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) null else line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
        }.toMap()

        val bodyBytes = when {
            headers["transfer-encoding"]?.contains("chunked") == true -> readChunked(reader)
            headers["content-length"] != null -> reader.readN(headers["content-length"]!!.toInt())
            else -> {
                val acc = mutableListOf<Byte>()
                while (true) {
                    val b = reader.read()
                    if (b < 0) break
                    acc += b.toByte()
                }
                acc.toByteArray()
            }
        }
        return HttpResponse(status, bodyBytes.toString(Charsets.UTF_8))
    }

    private fun readChunked(reader: ByteReader): ByteArray {
        val out = mutableListOf<Byte>()
        while (true) {
            val sizeLine = StringBuilder()
            var b = reader.read()
            while (b >= 0 && b != 10) {
                if (b != 13) sizeLine.append(b.toChar())
                b = reader.read()
            }
            val size = sizeLine.toString().trim().substringBefore(';').toIntOrNull(16) ?: 0
            if (size == 0) {
                // Trailer section: consume until empty line.
                var prevEmpty = true
                var lineStart = true
                while (true) {
                    val c = reader.read()
                    if (c < 0) break
                    if (c == 10) {
                        if (lineStart) break
                        lineStart = true
                    } else if (c != 13) {
                        lineStart = false
                    }
                    @Suppress("UNUSED_EXPRESSION")
                    prevEmpty
                }
                break
            }
            val chunk = reader.readN(size)
            out.addAll(chunk.toList())
            // Consume the CRLF after the chunk.
            var c1 = reader.read()
            if (c1 == 13) c1 = reader.read()
            @Suppress("UNUSED_EXPRESSION")
            c1
        }
        return out.toByteArray()
    }

    // --- JSON mapping -------------------------------------------------------------

    private fun jsonBody(vararg pairs: Pair<String, Any?>): String {
        val sb = StringBuilder("{")
        pairs.forEachIndexed { i, (k, v) ->
            if (i > 0) sb.append(',')
            sb.append(jsonString(k))
            sb.append(':')
            when (v) {
                null -> sb.append("null")
                is Number, is Boolean -> sb.append(v.toString())
                else -> sb.append(jsonString(v.toString()))
            }
        }
        return sb.append('}').toString()
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    private fun parseJson(body: String): JsonObject =
        Json.parseToJsonElement(body).jsonObject

    private fun JsonObject.optString(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.optInt(key: String): Int? =
        this[key]?.jsonPrimitive?.intOrNull

    private fun JsonObject.optLong(key: String): Long? =
        this[key]?.jsonPrimitive?.longOrNull

    private fun JsonObject.optDouble(key: String): Double? =
        this[key]?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.optBool(key: String): Boolean? =
        this[key]?.jsonPrimitive?.booleanOrNull

    private fun JsonObject.optStringList(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()

    private fun parseStatus(body: String): BackendTailscaleStatus {
        val obj = runCatching { parseJson(body) }.getOrElse {
            return BackendTailscaleStatus(state = "Error", lastError = "unparseable status: $body")
        }
        return BackendTailscaleStatus(
            state = obj.optString("state") ?: "Stopped",
            authUrl = obj.optString("authUrl"),
            selfHostname = obj.optString("selfHostname"),
            selfIp = obj.optString("selfIp"),
            tailnetName = obj.optString("tailnetName"),
            magicDnsSuffix = obj.optString("magicDnsSuffix"),
            proxyPort = obj.optInt("proxyPort") ?: 0,
            peersVersion = obj.optLong("peersVersion") ?: 0L,
            lastError = obj.optString("lastError"),
            detail = obj.optString("detail"),
        )
    }

    private fun parsePeers(body: String): List<BackendTailscalePeer> {
        val arr = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrElse { return emptyList() }
        return arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            BackendTailscalePeer(
                id = obj.optString("id") ?: "",
                hostName = obj.optString("hostName") ?: "",
                dnsName = obj.optString("dnsName") ?: "",
                ips = obj.optStringList("ips"),
                os = obj.optString("os") ?: "",
                online = obj.optBool("online") ?: false,
                sshHostKeys = obj.optBool("sshHostKeys") ?: false,
                primaryRoutes = obj.optStringList("primaryRoutes"),
                curAddr = obj.optString("curAddr") ?: "",
                relay = obj.optString("relay") ?: "",
                active = obj.optBool("active") ?: false,
            )
        }
    }

    private fun parsePing(body: String): BackendPingResult {
        val obj = runCatching { parseJson(body) }.getOrElse {
            return BackendPingResult(error = body.ifBlank { "unparseable ping response" })
        }
        return BackendPingResult(
            ip = obj.optString("ip") ?: "",
            nodeName = obj.optString("nodeName") ?: "",
            latencyMs = obj.optDouble("latencyMs") ?: 0.0,
            direct = obj.optBool("direct") ?: false,
            endpoint = obj.optString("endpoint") ?: "",
            derpRegionCode = obj.optString("derpRegionCode") ?: "",
            derpRegionId = obj.optInt("derpRegionId") ?: 0,
            peerRelay = obj.optString("peerRelay") ?: "",
            error = obj.optString("error"),
        )
    }

    private fun parseForwards(body: String): List<BackendForward> {
        val arr = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrElse { return emptyList() }
        return arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val port = obj.optInt("localPort") ?: return@mapNotNull null
            BackendForward(
                localPort = port,
                targetHost = obj.optString("targetHost") ?: "",
                targetPort = obj.optInt("targetPort") ?: 0,
            )
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger("DesktopTailscaleBackend")

        const val AUTH_KEY_SEALED_NAME = "tailscale_auth_key.sealed"
        const val AUTH_KEY_ALIAS = "tailscale_auth_key"
        const val TSBRIDGE_BIN_PROPERTY = "shellsurge.tsbridge.bin"

        private const val AUTH_KEY_IV_BYTES = 12
        private const val DAEMON_START_TIMEOUT_MS = 15_000L
        private const val POLL_INTERVAL_MS = 1_000L

        /** Per-exchange wall clock: the daemon is local; anything slower is a hang, not latency. */
        private const val IPC_TIMEOUT_MS = 5_000L

        /**
         * Wall clock bound for the /start exchange: tsnet bring-up can take tens of seconds,
         * so it gets its own deadline instead of the generic IPC bound (audit M4).
         */
        private const val START_TIMEOUT_MS = 60_000L

        /** Best-effort stop on the exit path; the join adds one second before giving up on it. */
        private const val STOP_TIMEOUT_MS = 3_000L

        fun defaultSocketPath(): Path = defaultSocketPath(System.getenv("XDG_RUNTIME_DIR"))

        /**
         * A relative [xdgRuntimeDir] would place the socket relative to the working
         * directory; reject it and fall back to the home-based path (audit L3).
         */
        internal fun defaultSocketPath(xdgRuntimeDir: String?): Path {
            val runtime = xdgRuntimeDir?.takeIf { it.isNotBlank() && File(it).isAbsolute }
            return if (runtime != null) {
                Paths.get(runtime, "app", "io.github.oreillymonitor.shellsurge", "tsbridge.sock")
            } else {
                Paths.get(System.getProperty("user.home"), ".local", "share", "shellsurge", "tsbridge.sock")
            }
        }

        /**
         * Resolution order: explicit env override, JVM system property (set by `:desktop:run`),
         * PATH, then absolute bundled locations — all only for absolute executable paths. A
         * relative candidate resolves against the working directory, so a planted
         * `build/shellsurge-tsbridge` in a cloned repo would be executed and handed the
         * stored auth key (audit H4).
         */
        fun resolveBinaryPath(): Path? = resolveBinaryPath(
            envBin = System.getenv("SHELLSURGE_TSBRIDGE_BIN"),
            pathEnv = System.getenv("PATH"),
            sysPropBin = System.getProperty(TSBRIDGE_BIN_PROPERTY),
            bundledCandidates = defaultBundledCandidates(),
        )

        private fun defaultBundledCandidates(): List<Path> = buildList {
            add(Paths.get("/app/bin/shellsurge-tsbridge"))
            System.getProperty("compose.application.resources.dir")
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    val resDir = Paths.get(raw)
                    if (resDir.isAbsolute) {
                        resDir.parent?.resolve("shellsurge-tsbridge")?.let(::add)
                        add(resDir.resolve("shellsurge-tsbridge"))
                    }
                }
        }

        internal fun resolveBinaryPath(
            envBin: String?,
            pathEnv: String?,
            sysPropBin: String? = null,
            bundledCandidates: List<Path> = emptyList(),
        ): Path? {
            envBin?.takeIf { it.isNotBlank() }?.let { value ->
                // A relative or non-executable override fails closed without falling through.
                return Paths.get(value).takeIf { it.isAbsolute && Files.isExecutable(it) }
            }
            sysPropBin?.takeIf { it.isNotBlank() }?.let { value ->
                // Same fail-closed rule for the Gradle-supplied system property.
                return Paths.get(value).takeIf { it.isAbsolute && Files.isExecutable(it) }
            }
            if (!pathEnv.isNullOrBlank()) {
                for (dir in pathEnv.split(File.pathSeparator)) {
                    if (dir.isBlank()) continue
                    val base = Paths.get(dir)
                    if (!base.isAbsolute) continue
                    val candidate = base.resolve("shellsurge-tsbridge")
                    if (Files.isExecutable(candidate)) return candidate
                }
            }
            for (candidate in bundledCandidates) {
                if (candidate.isAbsolute && Files.isExecutable(candidate)) return candidate
            }
            return null
        }
    }
}
