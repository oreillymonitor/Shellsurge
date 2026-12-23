package io.github.lordofpolls.shellwave.desktop

import java.awt.Toolkit
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Boot-time Linux display scaling and X11 `WM_CLASS` helpers.
 *
 * On GNOME Wayland with `xwayland-native-scaling` (especially mixed-DPI / eGPU setups),
 * Mutter scales the XWayland framebuffer to 2× and advertises `Xft.dpi: 192` while leaving
 * `GDK_SCALE` unset. OpenJDK's `XToolkit` ignores `Xft.dpi` and renders at 1× unless
 * `sun.java2d.uiScale` is set before AWT initializes.
 */
object DesktopDisplayScale {

    private val XFT_DPI_REGEX = Regex("""(?m)^\s*Xft\.dpi:\s*([0-9]+(?:\.[0-9]+)?)\s*$""")
    private const val BASE_DPI = 96.0
    private const val MIN_SCALE = 0.75
    private const val MAX_SCALE = 4.0

    fun parseXftDpi(xrdbOutput: String): Double? =
        XFT_DPI_REGEX.find(xrdbOutput)?.groupValues?.getOrNull(1)?.toDoubleOrNull()

    fun formatUiScale(scale: Double): String {
        val rounded = Math.round(scale * 100.0) / 100.0
        val formatted = String.format(Locale.US, "%.2f", rounded)
        return formatted.trimEnd('0').trimEnd('.')
    }

    /**
     * Resolution order:
     * 1. Explicit `-Dsun.java2d.uiScale` system property -> return null (leave caller's value untouched).
     * 2. Explicit `prefs.json` `window.uiScale` (non-blank, not `"AUTO"`, in `0.75..4.0`).
     * 3. Explicit `SHELLSURGE_UI_SCALE` env var (non-blank, not `"AUTO"`, in `0.75..4.0`).
     * 4. If `GDK_SCALE` > 1.0 -> return null (OpenJDK already scales from `GDK_SCALE`).
     * 5. Query `Xft.dpi` via [xftDpiProvider]; if `dpi / 96.0` is in `1.01..4.0`, return formatted scale.
     */
    fun resolveBootUiScale(
        explicitSystemProp: String?,
        prefsScale: String?,
        envScale: String?,
        gdkScale: String?,
        xftDpiProvider: () -> Double?,
    ): String? {
        if (!explicitSystemProp.isNullOrBlank()) return null

        parseValidOverride(prefsScale)?.let { return it }
        parseValidOverride(envScale)?.let { return it }

        val gdk = gdkScale?.trim()?.toDoubleOrNull()
        if (gdk != null && gdk > 1.0) return null

        val dpi = runCatching { xftDpiProvider() }.getOrNull() ?: return null
        val scale = dpi / BASE_DPI
        return if (scale in 1.01..MAX_SCALE) formatUiScale(scale) else null
    }

    private fun parseValidOverride(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("AUTO", ignoreCase = true) }
            ?: return null
        val parsed = clean.toDoubleOrNull() ?: return null
        return if (parsed in MIN_SCALE..MAX_SCALE) clean else null
    }

    fun queryXftDpi(): Double? = runCatching {
        val xrdb = resolveAbsoluteExecutable(
            preferred = listOf("/usr/bin/xrdb"),
            pathEnv = System.getenv("PATH"),
            name = "xrdb",
        ) ?: return null
        val proc = ProcessBuilder(xrdb.toString(), "-query")
            .redirectErrorStream(false)
            .start()
        val out = proc.inputStream.bufferedReader(Charsets.UTF_8)
        val finished = proc.waitFor(1, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            return null
        }
        if (proc.exitValue() != 0) return null
        parseXftDpi(out.readText())
    }.getOrNull()

    /**
     * Sets X11 `WM_CLASS` (`sun.awt.X11.XToolkit.awtAppClassName`) so GNOME Shell displays
     * `ShellSurge` instead of the mangled Kotlin main-class name (`io-githu...p-MainKt`),
     * and matches `StartupWMClass` inside Flatpak.
     */
    fun applyAwtAppClassName(isFlatpak: Boolean = File("/.flatpak-info").exists()) {
        val appName = if (isFlatpak) "io.github.oreillymonitor.shellsurge" else "ShellSurge"
        runCatching {
            val toolkit = Toolkit.getDefaultToolkit()
            if (toolkit.javaClass.name == "sun.awt.X11.XToolkit") {
                val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
                field.isAccessible = true
                field.set(toolkit, appName)
            }
        }
    }

    internal fun resolveAbsoluteExecutable(
        preferred: List<String>,
        pathEnv: String?,
        name: String,
    ): Path? {
        for (raw in preferred) {
            val p = Paths.get(raw)
            if (p.isAbsolute && Files.isExecutable(p)) return p
        }
        if (!pathEnv.isNullOrBlank()) {
            for (dir in pathEnv.split(File.pathSeparator)) {
                if (dir.isBlank()) continue
                val base = Paths.get(dir)
                if (!base.isAbsolute) continue
                val candidate = base.resolve(name)
                if (Files.isExecutable(candidate)) return candidate
            }
        }
        return null
    }
}
