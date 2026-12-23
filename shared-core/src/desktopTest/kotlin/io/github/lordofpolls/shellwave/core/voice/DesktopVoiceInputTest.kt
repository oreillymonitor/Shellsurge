package io.github.lordofpolls.shellwave.core.voice

import io.github.lordofpolls.shellwave.core.ai.HttpExchangeResponse
import io.github.lordofpolls.shellwave.core.crypto.DesktopMasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.PortalSecretSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class DesktopVoiceInputTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun configValidationRejectsRelativeWhisperPathsAndRemoteHttp() {
        assertNull(VoiceSttConfig(mode = VoiceSttMode.DISABLED).validationError())

        val relModel = VoiceSttConfig(
            mode = VoiceSttMode.LOCAL_WHISPER_CLI,
            whisperModelPath = "models/ggml-base.bin",
        )
        assertTrue(relModel.validationError()!!.contains("absolute"))

        val relBin = VoiceSttConfig(
            mode = VoiceSttMode.LOCAL_WHISPER_CLI,
            whisperBin = "./whisper-cli",
            whisperModelPath = "/opt/models/ggml-base.bin",
        )
        assertTrue(relBin.validationError()!!.contains("absolute"))

        assertNull(
            VoiceSttConfig(
                mode = VoiceSttMode.LOCAL_WHISPER_CLI,
                whisperBin = "/usr/bin/whisper-cli",
                whisperModelPath = "/opt/models/ggml-base.bin",
            ).validationError(),
        )

        val remoteHttp = VoiceSttConfig(
            mode = VoiceSttMode.OPENAI_COMPATIBLE,
            apiBaseUrl = "http://stt.example.com/v1",
            apiModel = "whisper-1",
        )
        assertTrue(remoteHttp.validationError()!!.contains("HTTPS"))

        assertNull(
            VoiceSttConfig(
                mode = VoiceSttMode.OPENAI_COMPATIBLE,
                apiBaseUrl = "http://127.0.0.1:8000/v1",
                apiModel = "whisper-1",
            ).validationError(),
        )
        assertNull(
            VoiceSttConfig(
                mode = VoiceSttMode.OPENAI_COMPATIBLE,
                apiBaseUrl = "https://api.openai.com/v1",
                apiModel = "whisper-1",
            ).validationError(),
        )
    }

    @Test
    fun resolveWhisperBinaryPathRejectsRelativeCandidates() {
        val binDir = tmp.newFolder("bin").toPath()
        val exe = binDir.resolve("whisper-cli").also {
            Files.writeString(it, "#!/bin/sh\n")
            Files.setPosixFilePermissions(it, PosixFilePermissions.fromString("rwx------"))
        }
        val emptyHome = tmp.newFolder("empty-home")
        assertEquals(exe, resolveWhisperBinaryPath(null, "$binDir${File.pathSeparator}.", homeDir = emptyHome))
        assertNull(resolveWhisperBinaryPath(null, ".", homeDir = emptyHome))
        assertNull(resolveWhisperBinaryPath("bin/whisper-cli", binDir.toString(), homeDir = emptyHome))
        assertEquals(exe, resolveWhisperBinaryPath(exe.toString(), null, homeDir = emptyHome))
    }

    @Test
    fun buildWavBytesWritesValidPcmHeader() {
        val pcm = ByteArray(320) { (it % 127).toByte() }
        val wav = buildWavBytes(pcm, sampleRate = 16_000, channels = 1, bitsPerSample = 16)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + pcm.size, bb.getInt(4))
        assertEquals(16_000, bb.getInt(24))
        assertEquals(pcm.size, bb.getInt(40))
        assertArrayEquals(pcm, wav.copyOfRange(44, wav.size))
    }

    @Test
    fun openAiCompatibleSttPostsMultipartAndParsesText() = runBlocking {
        var capturedUrl: String? = null
        var capturedAuth: String? = null
        var capturedModel: String? = null
        var capturedFileSize = 0
        val backend = DesktopSpeechToTextBackend(
            configProvider = {
                VoiceSttConfig(
                    mode = VoiceSttMode.OPENAI_COMPATIBLE,
                    apiBaseUrl = "https://api.example.com/v1/",
                    apiModel = "whisper-large-v3",
                )
            },
            apiKeyProvider = { "sk-stt-secret" },
            exchange = MultipartHttpExchange { url, headers, fields, fileField, fileName, contentType, bytes ->
                capturedUrl = url
                capturedAuth = headers["Authorization"]
                capturedModel = fields["model"]
                assertEquals("file", fileField)
                assertEquals("audio.wav", fileName)
                assertEquals("audio/wav", contentType)
                capturedFileSize = bytes.size
                HttpExchangeResponse(200, """{"text":"run the unit tests"}""")
            },
        )
        val wav = buildWavBytes(ByteArray(64))
        val result = backend.transcribe(wav)
        assertTrue("transcribe failed: ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("run the unit tests", result.getOrThrow())
        assertEquals("https://api.example.com/v1/audio/transcriptions", capturedUrl)
        assertEquals("Bearer sk-stt-secret", capturedAuth)
        assertEquals("whisper-large-v3", capturedModel)
        assertEquals(wav.size, capturedFileSize)
    }

    @Test
    fun localWhisperCliWrites0600TempWavParsesOutputAndCleansUp() = runBlocking {
        val dir = tmp.newFolder("whisper").toPath()
        val capturedWavPath = dir.resolve("wavpath.txt")
        val capturedPerms = dir.resolve("wavperms.txt")
        val model = dir.resolve("ggml-base.bin").also { Files.write(it, byteArrayOf(1, 2, 3)) }
        val stub = dir.resolve("whisper-cli").also {
            Files.writeString(
                it,
                """
                #!/bin/sh
                wav=""
                prev=""
                for arg in "$@"; do
                  if [ "${'$'}prev" = "-f" ]; then wav="${'$'}arg"; fi
                  prev="${'$'}arg"
                done
                echo "${'$'}wav" > "$capturedWavPath"
                stat -c '%a' "${'$'}wav" > "$capturedPerms"
                echo "[00:00:00.000 --> 00:00:02.000]  hello from whisper"
                echo "[BLANK_AUDIO]"
                """.trimIndent() + "\n",
            )
            Files.setPosixFilePermissions(it, PosixFilePermissions.fromString("rwx------"))
        }

        val backend = DesktopSpeechToTextBackend(
            configProvider = {
                VoiceSttConfig(
                    mode = VoiceSttMode.LOCAL_WHISPER_CLI,
                    whisperBin = stub.toString(),
                    whisperModelPath = model.toString(),
                )
            },
            apiKeyProvider = { null },
        )
        val result = backend.transcribe(buildWavBytes(ByteArray(128)))
        assertTrue("whisper cli failed: ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("hello from whisper", result.getOrThrow())
        assertEquals("600", Files.readString(capturedPerms).trim())
        val tempWavUsed = File(Files.readString(capturedWavPath).trim())
        assertFalse("temp wav must be deleted after transcription", tempWavUsed.exists())
    }

    @Test
    fun voiceApiKeyStoreSealsWith0600AndRoundTrips() = runBlocking {
        val master = DesktopMasterKeyProvider(
            stateDir = tmp.newFolder("vault"),
            portalSecretSource = PortalSecretSource { ByteArray(32) { it.toByte() } },
        )
        val sealed = tmp.newFolder("keys").resolve(VoiceSttApiKeyStore.SEALED_FILE_NAME)
        val store = VoiceSttApiKeyStore(master, sealed)
        assertNull(store.load())

        store.save("sk-voice-123")
        assertTrue(sealed.exists())
        assertEquals(
            "rw-------",
            PosixFilePermissions.toString(Files.getPosixFilePermissions(sealed.toPath())),
        )
        assertFalse(sealed.readBytes().toString(Charsets.ISO_8859_1).contains("sk-voice-123"))
        assertEquals("sk-voice-123", store.load())
        assertNotNull(DesktopSpeechToTextBackend.normalizeTranscriptionsUrl("http://127.0.0.1:8000/v1"))
    }
}
