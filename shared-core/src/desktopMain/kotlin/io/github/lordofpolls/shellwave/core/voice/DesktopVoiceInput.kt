package io.github.lordofpolls.shellwave.core.voice

import io.github.lordofpolls.shellwave.core.ai.AiProviderConfig
import io.github.lordofpolls.shellwave.core.ai.HttpExchangeResponse
import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

/** Speech-to-text backend mode for Linux voice input. */
enum class VoiceSttMode {
    DISABLED,
    LOCAL_WHISPER_CLI,
    OPENAI_COMPATIBLE,
}

data class VoiceSttConfig(
    val mode: VoiceSttMode = VoiceSttMode.DISABLED,
    val whisperBin: String = "",
    val whisperModelPath: String = "",
    val apiBaseUrl: String = "",
    val apiModel: String = DEFAULT_STT_MODEL,
) {
    val isLoopbackBaseUrl: Boolean get() = AiProviderConfig.isLoopbackUrl(apiBaseUrl)

    fun validationError(): String? = when (mode) {
        VoiceSttMode.DISABLED -> null
        VoiceSttMode.LOCAL_WHISPER_CLI -> when {
            whisperModelPath.isBlank() -> "Whisper model path is required"
            !File(whisperModelPath.trim()).isAbsolute -> "Whisper model path must be absolute"
            whisperBin.isNotBlank() && !File(whisperBin.trim()).isAbsolute -> "Whisper binary path must be absolute"
            else -> null
        }
        VoiceSttMode.OPENAI_COMPATIBLE -> when {
            apiBaseUrl.isBlank() -> "STT endpoint URL is required"
            apiModel.isBlank() -> "STT model ID is required"
            !isLoopbackBaseUrl && !apiBaseUrl.trim().startsWith("https://", ignoreCase = true) ->
                "Non-local STT endpoints must use HTTPS"
            else -> null
        }
    }

    companion object {
        const val DEFAULT_STT_MODEL = "whisper-1"
    }
}

object VoiceSttPreferences {
    private const val KEY_MODE = "voice.stt.mode"
    private const val KEY_WHISPER_BIN = "voice.stt.whisperBin"
    private const val KEY_WHISPER_MODEL = "voice.stt.whisperModelPath"
    private const val KEY_API_BASE_URL = "voice.stt.apiBaseUrl"
    private const val KEY_API_MODEL = "voice.stt.apiModel"

    fun load(store: KeyValueStore): VoiceSttConfig = VoiceSttConfig(
        mode = runCatching {
            VoiceSttMode.valueOf(store.getString(KEY_MODE, VoiceSttMode.DISABLED.name) ?: VoiceSttMode.DISABLED.name)
        }.getOrDefault(VoiceSttMode.DISABLED),
        whisperBin = store.getString(KEY_WHISPER_BIN, "") ?: "",
        whisperModelPath = store.getString(KEY_WHISPER_MODEL, "") ?: "",
        apiBaseUrl = store.getString(KEY_API_BASE_URL, "") ?: "",
        apiModel = store.getString(KEY_API_MODEL, VoiceSttConfig.DEFAULT_STT_MODEL)
            ?.ifBlank { VoiceSttConfig.DEFAULT_STT_MODEL } ?: VoiceSttConfig.DEFAULT_STT_MODEL,
    )

    fun save(store: KeyValueStore, config: VoiceSttConfig) {
        store.putString(KEY_MODE, config.mode.name)
        store.putString(KEY_WHISPER_BIN, config.whisperBin.trim())
        store.putString(KEY_WHISPER_MODEL, config.whisperModelPath.trim())
        store.putString(KEY_API_BASE_URL, config.apiBaseUrl.trim())
        store.putString(KEY_API_MODEL, config.apiModel.trim().ifBlank { VoiceSttConfig.DEFAULT_STT_MODEL })
    }
}

/**
 * Vault-sealed storage for the STT API key (`voice_stt_api_key.sealed`, created 0600 at syscall).
 */
class VoiceSttApiKeyStore(
    private val masterKey: MasterKeyProvider,
    private val sealedFile: File,
) {
    suspend fun load(): String? {
        if (!sealedFile.exists()) return null
        return runCatching {
            val raw = sealedFile.readBytes()
            require(raw.size > IV_BYTES) { "corrupt sealed STT key" }
            val box = SealedBox(
                iv = raw.copyOfRange(0, IV_BYTES),
                ciphertext = raw.copyOfRange(IV_BYTES, raw.size),
            )
            masterKey.unseal(ALIAS, box).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun save(apiKey: String) {
        val trimmed = apiKey.trim()
        require(trimmed.isNotEmpty()) { "API key must not be blank" }
        val box = masterKey.seal(ALIAS, trimmed.toByteArray(Charsets.UTF_8))
        sealedFile.parentFile?.mkdirs()
        val tmp = sealedFile.toPath().resolveSibling(sealedFile.name + ".tmp")
        Files.deleteIfExists(tmp)
        Files.createFile(
            tmp,
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
        Files.write(tmp, box.iv + box.ciphertext)
        if (!tmp.toFile().renameTo(sealedFile)) {
            Files.copy(tmp, sealedFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.deleteIfExists(tmp)
        }
        runCatching {
            Files.setPosixFilePermissions(sealedFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
        logger.info("sealed voice STT API key stored at {}", sealedFile.absolutePath)
    }

    companion object {
        const val ALIAS = "voice_stt_api_key"
        const val SEALED_FILE_NAME = "voice_stt_api_key.sealed"
        private const val IV_BYTES = 12
        private val logger = LoggerFactory.getLogger("VoiceSttApiKeyStore")
    }
}

/**
 * Encodes signed 16-bit little-endian PCM bytes into a standard 44-byte-header RIFF/WAVE file.
 */
internal fun buildWavBytes(
    pcmData: ByteArray,
    sampleRate: Int = 16_000,
    channels: Int = 1,
    bitsPerSample: Int = 16,
): ByteArray {
    val byteRate = sampleRate * channels * (bitsPerSample / 8)
    val blockAlign = channels * (bitsPerSample / 8)
    val buffer = ByteBuffer.allocate(44 + pcmData.size).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
    buffer.putInt(36 + pcmData.size)
    buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
    buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
    buffer.putInt(16) // PCM fmt chunk size
    buffer.putShort(1.toShort()) // AudioFormat = PCM
    buffer.putShort(channels.toShort())
    buffer.putInt(sampleRate)
    buffer.putInt(byteRate)
    buffer.putShort(blockAlign.toShort())
    buffer.putShort(bitsPerSample.toShort())
    buffer.put("data".toByteArray(Charsets.US_ASCII))
    buffer.putInt(pcmData.size)
    buffer.put(pcmData)
    return buffer.array()
}

/**
 * Finds an executable on absolute `PATH` directories only (never resolves relative paths against cwd).
 */
internal fun resolveAbsoluteExecutable(names: List<String>, pathEnv: String?): Path? {
    if (pathEnv.isNullOrBlank()) return null
    for (dir in pathEnv.split(File.pathSeparator)) {
        if (dir.isBlank()) continue
        val base = Paths.get(dir)
        if (!base.isAbsolute) continue
        for (name in names) {
            val candidate = base.resolve(name)
            if (Files.isExecutable(candidate) && !Files.isDirectory(candidate)) return candidate
        }
    }
    return null
}

/**
 * Resolves the Whisper CLI binary: explicit absolute path first, otherwise `whisper-cli`,
 * `whisper-cpp`, or `whisper` from absolute `PATH` entries, then `~/.local/bin/whisper-cli`
 * or `~/.local/bin/whisper-cpp`. Relative overrides fail closed.
 */
internal fun resolveWhisperBinaryPath(
    configuredBin: String?,
    pathEnv: String?,
    homeDir: File = File(System.getProperty("user.home", "")),
): Path? {
    configuredBin?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        val path = Paths.get(raw)
        if (!path.isAbsolute) return null
        return path.takeIf { Files.isExecutable(it) && !Files.isDirectory(it) }
    }
    resolveAbsoluteExecutable(listOf("whisper-cli", "whisper-cpp", "whisper"), pathEnv)?.let { return it }
    if (homeDir.path.isNotBlank() && homeDir.isAbsolute) {
        val localBin = homeDir.toPath().resolve(".local/bin")
        for (name in listOf("whisper-cli", "whisper-cpp")) {
            val candidate = localBin.resolve(name)
            if (Files.isExecutable(candidate) && !Files.isDirectory(candidate)) return candidate
        }
    }
    return null
}

internal fun createPrivateTempWav(prefix: String = "shellsurge-voice-"): Path =
    Files.createTempFile(
        prefix,
        ".wav",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
    )

/**
 * Linux microphone recorder capturing 16 kHz / 16-bit / mono PCM WAV.
 * Prefers PipeWire `pw-record`, then PulseAudio `parecord`, then JDK `TargetDataLine`.
 * Temp WAV files are created `0600` and always deleted on stop/cancel.
 */
class DesktopAudioRecorder(
    private val pathEnvProvider: () -> String? = { System.getenv("PATH") },
) {
    private sealed interface ActiveCapture {
        data class ProcessCapture(val process: Process, val wavPath: Path) : ActiveCapture
        data class JdkCapture(
            val line: TargetDataLine,
            val pcmOut: ByteArrayOutputStream,
            val thread: Thread,
            @Volatile var keepReading: Boolean = true,
        ) : ActiveCapture
    }

    private val lock = Any()
    private var active: ActiveCapture? = null
    private var watchdogThread: Thread? = null

    val isRecording: Boolean
        get() = synchronized(lock) { active != null }

    fun startRecording(
        maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
        onAutoStop: (() -> Unit)? = null,
    ): Result<Unit> = runCatching {
        synchronized(lock) {
            check(active == null) { "Microphone is already recording" }
            val pathEnv = pathEnvProvider()
            val pwRecord = resolveAbsoluteExecutable(listOf("pw-record"), pathEnv)
            val paRecord = if (pwRecord == null) resolveAbsoluteExecutable(listOf("parecord"), pathEnv) else null

            val capture: ActiveCapture = when {
                pwRecord != null -> {
                    val wav = createPrivateTempWav()
                    try {
                        val proc = ProcessBuilder(
                            pwRecord.toString(),
                            "--format=s16",
                            "--rate=$SAMPLE_RATE",
                            "--channels=$CHANNELS",
                            wav.toString(),
                        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                        ActiveCapture.ProcessCapture(proc, wav)
                    } catch (e: Exception) {
                        runCatching { Files.deleteIfExists(wav) }
                        throw e
                    }
                }
                paRecord != null -> {
                    val wav = createPrivateTempWav()
                    try {
                        val proc = ProcessBuilder(
                            paRecord.toString(),
                            "--file-format=wav",
                            "--format=s16le",
                            "--rate=$SAMPLE_RATE",
                            "--channels=$CHANNELS",
                            wav.toString(),
                        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                        ActiveCapture.ProcessCapture(proc, wav)
                    } catch (e: Exception) {
                        runCatching { Files.deleteIfExists(wav) }
                        throw e
                    }
                }
                else -> startJdkLine()
            }

            active = capture
            if (maxDurationMs > 0L) {
                watchdogThread = Thread({
                    try {
                        Thread.sleep(maxDurationMs)
                        if (isRecording) onAutoStop?.invoke()
                    } catch (_: InterruptedException) {
                        // Stopped normally before max duration.
                    }
                }, "shellsurge-mic-watchdog").apply {
                    isDaemon = true
                    start()
                }
            }
        }
    }

    private fun startJdkLine(): ActiveCapture.JdkCapture {
        val format = AudioFormat(SAMPLE_RATE.toFloat(), BITS_PER_SAMPLE, CHANNELS, true, false)
        val info = DataLine.Info(TargetDataLine::class.java, format)
        check(AudioSystem.isLineSupported(info)) {
            "No microphone backend available (install pw-record or parecord, or check audio device)"
        }
        val line = (AudioSystem.getLine(info) as TargetDataLine).apply {
            open(format)
            start()
        }
        val pcmOut = ByteArrayOutputStream()
        lateinit var capture: ActiveCapture.JdkCapture
        val thread = Thread({
            val buf = ByteArray(4096)
            while (capture.keepReading) {
                val read = line.read(buf, 0, buf.size)
                if (read > 0) {
                    synchronized(pcmOut) { pcmOut.write(buf, 0, read) }
                }
            }
        }, "shellsurge-mic-jdk").apply { isDaemon = true }
        capture = ActiveCapture.JdkCapture(line, pcmOut, thread)
        thread.start()
        return capture
    }

    fun stopRecording(): Result<ByteArray> = runCatching {
        val capture: ActiveCapture
        synchronized(lock) {
            watchdogThread?.interrupt()
            watchdogThread = null
            capture = active ?: error("Microphone is not recording")
            active = null
        }

        when (capture) {
            is ActiveCapture.ProcessCapture -> {
                try {
                    stopProcessGracefully(capture.process)
                    val bytes = if (Files.exists(capture.wavPath)) Files.readAllBytes(capture.wavPath) else ByteArray(0)
                    check(bytes.size > WAV_HEADER_BYTES) { "No audio captured from microphone" }
                    bytes
                } finally {
                    runCatching { Files.deleteIfExists(capture.wavPath) }
                }
            }
            is ActiveCapture.JdkCapture -> {
                capture.keepReading = false
                runCatching { capture.line.stop() }
                runCatching { capture.line.close() }
                runCatching { capture.thread.join(2_000L) }
                val pcm = synchronized(capture.pcmOut) { capture.pcmOut.toByteArray() }
                check(pcm.isNotEmpty()) { "No audio captured from microphone" }
                buildWavBytes(pcm, SAMPLE_RATE, CHANNELS, BITS_PER_SAMPLE)
            }
        }
    }

    fun cancel() {
        val capture: ActiveCapture?
        synchronized(lock) {
            watchdogThread?.interrupt()
            watchdogThread = null
            capture = active
            active = null
        }
        when (capture) {
            is ActiveCapture.ProcessCapture -> {
                runCatching { capture.process.destroyForcibly() }
                runCatching { capture.process.waitFor(1, TimeUnit.SECONDS) }
                runCatching { Files.deleteIfExists(capture.wavPath) }
            }
            is ActiveCapture.JdkCapture -> {
                capture.keepReading = false
                runCatching { capture.line.stop() }
                runCatching { capture.line.close() }
                runCatching { capture.thread.join(1_000L) }
            }
            null -> Unit
        }
    }

    private fun stopProcessGracefully(process: Process) {
        if (process.isAlive) {
            // SIGINT lets pw-record/parecord flush buffers and finalize the RIFF/WAVE header.
            val sigintSent = runCatching {
                ProcessBuilder("kill", "-INT", process.pid().toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor(1, TimeUnit.SECONDS)
            }.getOrDefault(false)
            if (!sigintSent) {
                runCatching { process.destroy() }
            }
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BITS_PER_SAMPLE = 16
        const val WAV_HEADER_BYTES = 44
        const val DEFAULT_MAX_DURATION_MS = 60_000L
    }
}

interface SpeechToTextBackend {
    suspend fun transcribe(wavBytes: ByteArray): Result<String>
}

fun interface MultipartHttpExchange {
    fun postMultipart(
        url: String,
        headers: Map<String, String>,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        fileContentType: String,
        fileBytes: ByteArray,
    ): HttpExchangeResponse
}

class JdkMultipartHttpExchange(
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .build(),
) : MultipartHttpExchange {
    override fun postMultipart(
        url: String,
        headers: Map<String, String>,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        fileContentType: String,
        fileBytes: ByteArray,
    ): HttpExchangeResponse {
        val boundary = "----ShellSurgeBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val body = buildMultipartBody(boundary, fields, fileFieldName, fileName, fileContentType, fileBytes)
        val builder = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return HttpExchangeResponse(status = response.statusCode(), body = response.body() ?: "")
    }
}

internal fun buildMultipartBody(
    boundary: String,
    fields: Map<String, String>,
    fileFieldName: String,
    fileName: String,
    fileContentType: String,
    fileBytes: ByteArray,
): ByteArray {
    val out = ByteArrayOutputStream()
    fun writeStr(s: String) = out.write(s.toByteArray(Charsets.UTF_8))

    for ((name, value) in fields) {
        writeStr("--$boundary\r\n")
        writeStr("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
        writeStr("$value\r\n")
    }
    writeStr("--$boundary\r\n")
    writeStr("Content-Disposition: form-data; name=\"$fileFieldName\"; filename=\"$fileName\"\r\n")
    writeStr("Content-Type: $fileContentType\r\n\r\n")
    out.write(fileBytes)
    writeStr("\r\n--$boundary--\r\n")
    return out.toByteArray()
}

/**
 * Dual Linux STT backend:
 * 1. [VoiceSttMode.LOCAL_WHISPER_CLI] — offline `whisper-cli` / `whisper-cpp` subprocess.
 * 2. [VoiceSttMode.OPENAI_COMPATIBLE] — multipart POST to `/audio/transcriptions` (works with
 *    local whisper-server/faster-whisper-server/Speaches or HTTPS OpenAI/Groq APIs).
 */
class DesktopSpeechToTextBackend(
    private val configProvider: () -> VoiceSttConfig,
    private val apiKeyProvider: suspend () -> String?,
    private val exchange: MultipartHttpExchange = JdkMultipartHttpExchange(),
    private val pathEnvProvider: () -> String? = { System.getenv("PATH") },
) : SpeechToTextBackend {

    override suspend fun transcribe(wavBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configProvider()
            when (config.mode) {
                VoiceSttMode.DISABLED ->
                    error("Voice transcription is disabled. Configure Whisper CLI or an STT endpoint in Settings → Voice input.")
                VoiceSttMode.LOCAL_WHISPER_CLI -> transcribeWithWhisperCli(config, wavBytes)
                VoiceSttMode.OPENAI_COMPATIBLE -> transcribeWithOpenAiApi(config, wavBytes)
            }
        }
    }

    private fun transcribeWithWhisperCli(config: VoiceSttConfig, wavBytes: ByteArray): String {
        config.validationError()?.let { error(it) }
        val bin = resolveWhisperBinaryPath(config.whisperBin, pathEnvProvider())
            ?: error("Whisper CLI binary not found (set an absolute path or install whisper-cli on PATH)")
        val modelPath = File(config.whisperModelPath.trim())
        check(modelPath.isFile) { "Whisper model file not found: ${modelPath.absolutePath}" }

        val tempWav = createPrivateTempWav("shellsurge-stt-")
        try {
            Files.write(tempWav, wavBytes)
            val process = ProcessBuilder(
                bin.toString(),
                "-m", modelPath.absolutePath,
                "-f", tempWav.toString(),
                "-nt",
                "--no-prints",
            ).redirectErrorStream(false).start()

            val stdout = StringBuilder()
            val stderr = StringBuilder()
            val outThread = Thread({
                runCatching { process.inputStream.bufferedReader().use { stdout.append(it.readText()) } }
            }, "whisper-stdout").apply { isDaemon = true; start() }
            val errThread = Thread({
                runCatching { process.errorStream.bufferedReader().use { stderr.append(it.readText()) } }
            }, "whisper-stderr").apply { isDaemon = true; start() }

            if (!process.waitFor(STT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                outThread.join(200)
                errThread.join(200)
                error("Whisper CLI timed out after ${STT_TIMEOUT_SECONDS}s")
            }
            outThread.join(500)
            errThread.join(500)
            check(process.exitValue() == 0) {
                "Whisper CLI failed (exit ${process.exitValue()}): ${stderr.toString().trim().take(200)}"
            }
            val transcript = parseWhisperCliOutput(stdout.toString())
            check(transcript.isNotBlank()) { "No speech recognized" }
            return transcript
        } finally {
            runCatching { Files.deleteIfExists(tempWav) }
        }
    }

    private suspend fun transcribeWithOpenAiApi(config: VoiceSttConfig, wavBytes: ByteArray): String {
        config.validationError()?.let { error(it) }
        val apiKey = apiKeyProvider()?.trim()?.takeIf { it.isNotEmpty() }
        val url = normalizeTranscriptionsUrl(config.apiBaseUrl)
        val headers = buildMap {
            if (apiKey != null) put("Authorization", "Bearer $apiKey")
        }
        val fields = mapOf(
            "model" to config.apiModel.trim(),
            "response_format" to "json",
        )
        val response = exchange.postMultipart(
            url = url,
            headers = headers,
            fields = fields,
            fileFieldName = "file",
            fileName = "audio.wav",
            fileContentType = "audio/wav",
            fileBytes = wavBytes,
        )
        check(response.status in 200..299) {
            "STT endpoint returned HTTP ${response.status}: ${response.body.take(200)}"
        }
        val text = parseTranscriptionResponse(response.body)
        check(text.isNotBlank()) { "STT endpoint returned empty transcript" }
        return text
    }

    companion object {
        private const val STT_TIMEOUT_SECONDS = 60L
        private val TIMESTAMP_PREFIX = Regex("""^\[[0-9:.]+\s*-->\s*[0-9:.]+]\s*""")

        /** Accepts a bare `…/v1` base or a full `…/audio/transcriptions` URL. */
        fun normalizeTranscriptionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/audio/transcriptions")) trimmed else "$trimmed/audio/transcriptions"
        }

        internal fun parseWhisperCliOutput(raw: String): String =
            raw.lines()
                .map { TIMESTAMP_PREFIX.replace(it.trim(), "").trim() }
                .filter { it.isNotEmpty() && !it.startsWith("[BLANK_AUDIO]") }
                .joinToString(" ")
                .trim()

        internal fun parseTranscriptionResponse(body: String): String {
            val trimmed = body.trim()
            if (trimmed.startsWith("{")) {
                val parsed = runCatching {
                    Json.parseToJsonElement(trimmed).jsonObject["text"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                if (parsed != null) return parsed.trim()
            }
            return trimmed
        }
    }
}
