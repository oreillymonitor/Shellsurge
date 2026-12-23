package io.github.lordofpolls.shellwave.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class DesktopVoiceSetupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun makeExecutable(file: File): File {
        file.parentFile.mkdirs()
        file.writeText("#!/bin/sh\nexit 0\n")
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        return file
    }

    @Test
    fun resolveWhisperBinaryFallsBackToLocalBin() {
        val home = tmp.newFolder("home")
        val bin = makeExecutable(home.resolve(".local/bin/whisper-cli"))
        val resolved = resolveWhisperBinaryPath(configuredBin = "", pathEnv = "/nonexistent/path", homeDir = home)
        assertNotNull(resolved)
        assertEquals(bin.toPath(), resolved)
    }

    @Test
    fun probeVoiceReadinessDetectsMicBinaryAndModels() {
        val fakeBin = tmp.newFolder("bin")
        val home = tmp.newFolder("home")
        val modelsDir = tmp.newFolder("models")
        makeExecutable(fakeBin.resolve("pw-record"))
        val whisper = makeExecutable(home.resolve(".local/bin/whisper-cli"))
        val modelFile = modelsDir.resolve("ggml-base.en.bin").apply { writeBytes(ByteArray(16)) }

        val status = probeVoiceReadiness(
            config = VoiceSttConfig(
                mode = VoiceSttMode.LOCAL_WHISPER_CLI,
                whisperBin = "",
                whisperModelPath = modelFile.absolutePath,
            ),
            modelsDir = modelsDir,
            pathEnv = fakeBin.absolutePath,
            homeDir = home,
        )

        assertEquals("PipeWire (pw-record)", status.micBackend)
        assertEquals(whisper.toPath(), status.whisperBinary)
        assertTrue(status.configuredModelExists)
        assertEquals(listOf(modelFile), status.discoveredModels)
    }
}
