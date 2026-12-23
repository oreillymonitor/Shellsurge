package io.github.lordofpolls.shellwave.core.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

const val FEDORA_WHISPER_INSTALL_CMD =
    "sudo dnf install -y git cmake gcc-c++ && " +
        "git clone --depth 1 https://github.com/ggml-org/whisper.cpp.git /tmp/whisper.cpp && " +
        "cmake -S /tmp/whisper.cpp -B /tmp/whisper.cpp/build -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=ON && " +
        "cmake --build /tmp/whisper.cpp/build --target whisper-cli -j\$(nproc) && " +
        "install -Dm755 /tmp/whisper.cpp/build/bin/whisper-cli ~/.local/bin/whisper-cli"

enum class WhisperModelPreset(
    val displayName: String,
    val fileName: String,
    val sizeLabel: String,
    val downloadUrl: String,
    val recommended: Boolean = false,
) {
    TINY_EN(
        displayName = "Tiny (English)",
        fileName = "ggml-tiny.en.bin",
        sizeLabel = "~75 MB · fastest",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
    ),
    BASE_EN(
        displayName = "Base (English)",
        fileName = "ggml-base.en.bin",
        sizeLabel = "~142 MB · recommended",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
        recommended = true,
    ),
    SMALL_EN(
        displayName = "Small (English)",
        fileName = "ggml-small.en.bin",
        sizeLabel = "~466 MB · high accuracy",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en.bin",
    ),
}

data class VoiceReadinessStatus(
    val micBackend: String?,
    val whisperBinary: Path?,
    val configuredModelExists: Boolean,
    val discoveredModels: List<File>,
    val canBuildWhisperLocally: Boolean,
    val missingBuildTools: List<String>,
)

fun probeVoiceReadiness(
    config: VoiceSttConfig,
    modelsDir: File,
    pathEnv: String? = System.getenv("PATH"),
    homeDir: File = File(System.getProperty("user.home", "")),
): VoiceReadinessStatus {
    val micBackend = when {
        resolveAbsoluteExecutable(listOf("pw-record"), pathEnv) != null -> "PipeWire (pw-record)"
        resolveAbsoluteExecutable(listOf("parecord"), pathEnv) != null -> "PulseAudio (parecord)"
        isJdkMicSupported() -> "Java Sound"
        else -> null
    }
    val whisperBinary = resolveWhisperBinaryPath(config.whisperBin, pathEnv, homeDir)
    val configuredModelExists = config.whisperModelPath.trim().let { raw ->
        raw.isNotEmpty() && File(raw).isFile
    }
    val searchDirs = buildList {
        add(modelsDir)
        if (homeDir.path.isNotBlank()) add(homeDir.resolve(".local/share/whisper"))
    }
    val discoveredModels = searchDirs
        .flatMap { dir ->
            dir.listFiles { file ->
                file.isFile && file.name.startsWith("ggml-") && file.name.endsWith(".bin")
            }?.toList().orEmpty()
        }
        .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        .sortedBy { it.name }

    val missingBuildTools = buildList {
        if (resolveAbsoluteExecutable(listOf("git"), pathEnv) == null) add("git")
        if (resolveAbsoluteExecutable(listOf("cmake"), pathEnv) == null) add("cmake")
        if (resolveAbsoluteExecutable(listOf("g++", "c++"), pathEnv) == null) add("gcc-c++")
    }

    return VoiceReadinessStatus(
        micBackend = micBackend,
        whisperBinary = whisperBinary,
        configuredModelExists = configuredModelExists,
        discoveredModels = discoveredModels,
        canBuildWhisperLocally = missingBuildTools.isEmpty(),
        missingBuildTools = missingBuildTools,
    )
}

private fun isJdkMicSupported(): Boolean = runCatching {
    val format = AudioFormat(
        DesktopAudioRecorder.SAMPLE_RATE.toFloat(),
        DesktopAudioRecorder.BITS_PER_SAMPLE,
        DesktopAudioRecorder.CHANNELS,
        true,
        false,
    )
    AudioSystem.isLineSupported(DataLine.Info(TargetDataLine::class.java, format))
}.getOrDefault(false)

/**
 * Downloads an official GGML Whisper model from HuggingFace into [modelsDir], streaming to a
 * temporary `.part` file and moving it atomically once verified.
 */
suspend fun downloadWhisperModel(
    preset: WhisperModelPreset,
    modelsDir: File,
    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
): Result<File> = withContext(Dispatchers.IO) {
    var partFile: File? = null
    try {
        modelsDir.mkdirs()
        val destFile = modelsDir.resolve(preset.fileName)
        val tmp = modelsDir.resolve("${preset.fileName}.part")
        partFile = tmp
        Files.deleteIfExists(tmp.toPath())

        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()
        val request = HttpRequest.newBuilder(URI.create(preset.downloadUrl))
            .timeout(Duration.ofMinutes(15))
            .GET()
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        check(response.statusCode() in 200..299) {
            "Model download failed (HTTP ${response.statusCode()})"
        }
        val totalBytes = response.headers().firstValueAsLong("Content-Length").orElse(-1L)
        var readBytes = 0L
        response.body().use { input ->
            tmp.outputStream().buffered(64 * 1024).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    readBytes += n
                    onProgress(readBytes, totalBytes)
                }
            }
        }
        check(readBytes >= 1_000_000L) {
            "Downloaded model looks incomplete ($readBytes bytes)"
        }
        Files.move(tmp.toPath(), destFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        partFile = null
        Result.success(destFile)
    } catch (e: kotlinx.coroutines.CancellationException) {
        partFile?.let { runCatching { Files.deleteIfExists(it.toPath()) } }
        throw e
    } catch (e: Exception) {
        partFile?.let { runCatching { Files.deleteIfExists(it.toPath()) } }
        Result.failure(e)
    }
}

/**
 * Clones and compiles `whisper.cpp`'s `whisper-cli` binary into [installBinDir] using direct
 * `ProcessBuilder` argv calls (no shell).
 */
suspend fun buildAndInstallWhisperCli(
    installBinDir: File,
    buildRootDir: File,
    pathEnv: String? = System.getenv("PATH"),
    onStatus: (String) -> Unit = {},
): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
        val git = resolveAbsoluteExecutable(listOf("git"), pathEnv)
            ?: error("Missing git. Run: sudo dnf install -y git cmake gcc-c++")
        val cmake = resolveAbsoluteExecutable(listOf("cmake"), pathEnv)
            ?: error("Missing cmake. Run: sudo dnf install -y git cmake gcc-c++")
        resolveAbsoluteExecutable(listOf("g++", "c++"), pathEnv)
            ?: error("Missing C++ compiler (g++). Run: sudo dnf install -y git cmake gcc-c++")

        buildRootDir.mkdirs()
        val srcDir = buildRootDir.resolve("whisper.cpp")
        val buildDir = srcDir.resolve("build")

        if (srcDir.resolve(".git").isDirectory) {
            onStatus("Updating whisper.cpp source…")
            runBuildStep(
                listOf(git.toString(), "-C", srcDir.absolutePath, "pull", "--ff-only"),
                "git pull",
            )
        } else {
            onStatus("Cloning whisper.cpp…")
            runBuildStep(
                listOf(
                    git.toString(),
                    "clone",
                    "--depth",
                    "1",
                    "https://github.com/ggml-org/whisper.cpp.git",
                    srcDir.absolutePath,
                ),
                "git clone",
            )
        }

        onStatus("Configuring build (cmake)…")
        runBuildStep(
            listOf(
                cmake.toString(),
                "-S", srcDir.absolutePath,
                "-B", buildDir.absolutePath,
                "-DCMAKE_BUILD_TYPE=Release",
                "-DBUILD_SHARED_LIBS=OFF",
                "-DWHISPER_BUILD_TESTS=OFF",
                "-DWHISPER_BUILD_EXAMPLES=ON",
            ),
            "cmake configure",
        )

        val jobs = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        onStatus("Compiling whisper-cli (-j$jobs)…")
        runBuildStep(
            listOf(
                cmake.toString(),
                "--build", buildDir.absolutePath,
                "--target", "whisper-cli",
                "-j", jobs.toString(),
            ),
            "cmake build",
            timeoutMinutes = 10L,
        )

        val builtBin = listOf(
            buildDir.resolve("bin/whisper-cli"),
            buildDir.resolve("whisper-cli"),
        ).firstOrNull { it.isFile } ?: error("Build finished but whisper-cli binary was not found under ${buildDir.absolutePath}")

        installBinDir.mkdirs()
        val target = installBinDir.resolve("whisper-cli")
        Files.copy(builtBin.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        runCatching {
            Files.setPosixFilePermissions(
                target.toPath(),
                PosixFilePermissions.fromString("rwxr-xr-x"),
            )
        }
        onStatus("Installed whisper-cli to ${target.absolutePath}")
        target
    }
}

private fun runBuildStep(args: List<String>, stepName: String, timeoutMinutes: Long = 5L) {
    val process = ProcessBuilder(args)
        .redirectErrorStream(true)
        .start()
    val output = StringBuilder()
    val reader = Thread({
        runCatching {
            process.inputStream.bufferedReader().use { r ->
                val lineBuf = CharArray(1024)
                while (true) {
                    val n = r.read(lineBuf)
                    if (n < 0) break
                    if (output.length > 8192) output.delete(0, output.length - 4096)
                    output.append(lineBuf, 0, n)
                }
            }
        }
    }, "whisper-build-log").apply { isDaemon = true; start() }

    val finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES)
    if (!finished) {
        process.destroyForcibly()
        reader.join(500)
        error("$stepName timed out after ${timeoutMinutes}m")
    }
    reader.join(1_000)
    check(process.exitValue() == 0) {
        val tail = output.toString().trim().takeLast(320)
        "$stepName failed (exit ${process.exitValue()}): $tail"
    }
}
