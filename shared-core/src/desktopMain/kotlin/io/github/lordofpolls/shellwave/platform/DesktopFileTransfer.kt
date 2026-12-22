package io.github.lordofpolls.shellwave.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import javax.swing.JFileChooser

/**
 * Linux file transfer via native Swing choosers on the EDT (T041): multi-pick for
 * upload, save dialog for downloads/exports. Headless environments degrade to
 * empty/null/false instead of throwing. (Under Flatpak the JDK's GTK-integrated
 * chooser routes through the desktop portal where available; no broad filesystem
 * permission is ever requested by this code itself.)
 */
class DesktopFileTransfer : PlatformFileTransfer {

    override suspend fun pickFilesToUpload(): List<LocalFileRef> = onEdt(emptyList()) {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.FILES_ONLY
            isMultiSelectionEnabled = true
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return@onEdt emptyList()
        chooser.selectedFiles.map { file ->
            LocalFileRef(
                displayName = file.name,
                sizeBytes = file.length(),
                opener = { runCatching { FileInputStream(file) }.getOrNull() },
            )
        }
    }

    override suspend fun pickDownloadTarget(suggestedName: String): LocalSaveRef? = onEdt(null) {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.FILES_ONLY
            selectedFile = File(suggestedName)
        }
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return@onEdt null
        val file = chooser.selectedFile
        LocalSaveRef(
            displayName = file.name,
            opener = { append ->
                runCatching { FileOutputStream(file, append) }.getOrNull()
            },
        )
    }

    override suspend fun pickTextFileContent(maxBytes: Long): NamedFileBytes? {
        val refs = pickFilesToUpload()
        val ref = refs.firstOrNull() ?: return null
        return ref.openInput()?.use { input ->
            readCapped(input, maxBytes)?.let { NamedFileBytes(ref.displayName, it) }
        }
    }

    override suspend fun saveExportFile(suggestedName: String, content: ByteArray): Boolean {
        val target = pickDownloadTarget(suggestedName) ?: return false
        return runCatching {
            target.openOutput(append = false)?.use { it.write(content) }
                ?: error("could not open $suggestedName for writing")
            true
        }.getOrDefault(false)
    }

    private suspend fun <T> onEdt(fallback: T, block: () -> T): T {
        if (GraphicsEnvironment.isHeadless()) return fallback
        return withContext(Dispatchers.Main) { runCatching { block() }.getOrDefault(fallback) }
    }
}

/**
 * Reads up to [maxBytes] from [input]; null when the stream exceeds the cap.
 *
 * Streamed in fixed chunks with only one byte read past the cap (to detect overflow), rather
 * than pre-allocating `cap + 1`: callers pass [Long.MAX_VALUE] ("no cap"), where `cap + 1`
 * overflows to `Int.MIN_VALUE` and `ByteArray(...)` throws.
 */
internal fun readCapped(input: InputStream, maxBytes: Long): ByteArray? {
    if (maxBytes < 0) return null
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        // Room left under the cap, plus one byte to detect overflow. Saturating: with
        // maxBytes == Long.MAX_VALUE, `maxBytes - total + 1` itself overflows negative.
        // total <= maxBytes is an invariant here (we return as soon as it is exceeded).
        val remaining = maxBytes - total
        val toRead = if (remaining >= buffer.size) buffer.size else (remaining + 1).toInt()
        if (toRead <= 0) return null
        val n = input.read(buffer, 0, toRead)
        if (n < 0) break
        if (n == 0) continue
        total += n
        if (total > maxBytes) return null
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
