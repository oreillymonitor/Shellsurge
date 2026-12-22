package io.github.lordofpolls.shellwave.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.util.concurrent.TimeUnit

/**
 * Desktop clipboard via the AWT system clipboard. PRIMARY selection is not exposed by
 * AWT, so it goes through `xsel`/`xclip` subprocesses when present (X11; on Wayland
 * there is no cross-client PRIMARY, helpers are absent and calls degrade to null/no-op).
 */
class DesktopPlatformClipboard : PlatformClipboard {
    override fun copyText(label: String, text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    }

    override fun pasteText(): String? = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) null
        else clipboard.getData(DataFlavor.stringFlavor) as? String
    }.getOrNull()

    override fun pastePrimarySelection(): String? {
        for (cmd in primaryReadCommands) {
            runCommandWithTimeout(*cmd, timeoutMs = 600L)?.let { out ->
                return out.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    override fun copyPrimarySelection(text: String) {
        if (text.isEmpty()) return
        for (cmd in primaryWriteCommands) {
            val written = runCatching {
                val process = ProcessBuilder(*cmd).start()
                process.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                if (process.waitFor(600, TimeUnit.MILLISECONDS)) {
                    process.exitValue() == 0
                } else {
                    process.destroyForcibly()
                    false
                }
            }.getOrDefault(false)
            if (written) return
        }
    }

    private companion object {
        val primaryReadCommands: List<Array<String>> = listOf(
            arrayOf("xsel", "--primary", "--output"),
            arrayOf("xclip", "-selection", "primary", "-o"),
        )
        val primaryWriteCommands: List<Array<String>> = listOf(
            arrayOf("xsel", "--primary", "--input"),
            arrayOf("xclip", "-selection", "primary", "-i"),
        )
    }
}

/** Desktop link opening via `xdg-open` (inside Flatpak this routes through the OpenURI portal). */
class DesktopPlatformLinkOpener : PlatformLinkOpener {
    override suspend fun openExternalUrl(url: String): Boolean {
        val scheme = url.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme != "http" && scheme != "https") return false
        return runCatching {
            ProcessBuilder("xdg-open", url)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
            true
        }.getOrDefault(false)
    }
}

/**
 * Desktop appearance, best-effort without a D-Bus client: GNOME `gsettings`
 * color-scheme first, then the KDE colour scheme name. Falls back to dark (the
 * contract's documented fallback). A live portal `Settings` subscription replaces
 * this when the desktop entry point wires it (T025).
 */
class DesktopSystemAppearanceProvider : SystemAppearanceProvider {
    override val isSystemDark: StateFlow<Boolean> by lazy {
        MutableStateFlow(detectDark())
    }
    override val systemAccentColorArgb: StateFlow<Int?> = MutableStateFlow(null)

    override fun systemUiFontFamily(): String? = runCatching {
        val out = runCommand("gsettings", "get", "org.gnome.desktop.interface", "font-name")
            ?.trim()?.trim('\'') ?: return null
        // "Cantarell Bold 11" -> family keeps everything before the trailing size.
        out.substringBeforeLast(" ", missingDelimiterValue = out)
            .takeIf { it.isNotBlank() && it.any { c -> c.isLetter() } }
    }.getOrNull()

    private fun detectDark(): Boolean {
        val scheme = runCommand("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")
        if (scheme != null) {
            if (scheme.contains("prefer-dark")) return true
            if (scheme.contains("prefer-light")) return false
        }
        val kde = runCommand(
            "kreadconfig5", "--file", "kdeglobals", "--group", "General", "--key", "ColorScheme",
        ) ?: runCommand(
            "kreadconfig6", "--file", "kdeglobals", "--group", "General", "--key", "ColorScheme",
        )
        if (kde != null && kde.contains("Dark", ignoreCase = true)) return true
        if (kde != null && kde.isNotBlank()) return false
        // GTK theme name ending in a *-dark variant is the last portable signal.
        val gtkTheme = System.getenv("GTK_THEME").orEmpty()
        if (gtkTheme.contains("dark", ignoreCase = true)) return true
        return true
    }

    private fun runCommand(vararg cmd: String): String? = runCommandWithTimeout(*cmd, timeoutMs = 2_000L)
}

/**
 * Runs [cmd] with a hard wall-clock timeout so a hung desktop helper cannot block
 * callers indefinitely. Output is drained on a daemon thread so pipe buffers never
 * stall the child before [Process.waitFor] returns.
 */
internal fun runCommandWithTimeout(vararg cmd: String, timeoutMs: Long): String? = runCatching {
    val process = ProcessBuilder(*cmd).redirectErrorStream(true).start()
    val output = StringBuilder()
    val reader = Thread {
        runCatching {
            process.inputStream.bufferedReader().use { r ->
                val buf = CharArray(1024)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    output.append(buf, 0, n)
                }
            }
        }
    }.apply {
        isDaemon = true
        start()
    }
    if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
        process.destroyForcibly()
        reader.join(200)
        return@runCatching null
    }
    reader.join(200)
    output.toString().takeIf { process.exitValue() == 0 }
}.getOrNull()
