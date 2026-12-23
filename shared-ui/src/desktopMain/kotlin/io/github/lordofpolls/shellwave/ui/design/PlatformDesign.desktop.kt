package io.github.lordofpolls.shellwave.ui.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.StringSelection
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Provided by `ShellSurgeDesktopTheme` from the OS appearance provider (XDG portal / GNOME / KDE). */
val LocalDesktopAccentColorArgb = staticCompositionLocalOf<Int?> { null }

actual fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000

@OptIn(ExperimentalComposeUiApi::class)
actual fun textClipEntry(text: String): ClipEntry = ClipEntry(StringSelection(text))

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? {
    val accent = LocalDesktopAccentColorArgb.current ?: return null
    return remember(accent, darkTheme) { desktopAccentColorScheme(accent, darkTheme) }
}

/**
 * Derives a cohesive Material 3 dark or light [ColorScheme] from a single OS accent seed colour
 * (zero external dependencies) so "System Accent" on Linux matches the desktop accent palette.
 */
internal fun desktopAccentColorScheme(accentArgb: Int, darkTheme: Boolean): ColorScheme {
    val (hue, sat, _) = rgbToHsl(accentArgb)
    val tertiaryHue = (hue + 35f) % 360f
    val neutralSat = (sat * 0.14f).coerceIn(0f, 0.12f)
    val mutedSat = (sat * 0.28f).coerceIn(0.08f, 0.30f)

    return if (darkTheme) {
        val primarySat = sat.coerceIn(0.35f, 0.88f)
        val tertiarySat = sat.coerceIn(0.28f, 0.72f)
        darkColorScheme(
            primary = hslColor(hue, primarySat, 0.72f),
            onPrimary = hslColor(hue, primarySat.coerceAtMost(0.55f), 0.14f),
            primaryContainer = hslColor(hue, (primarySat * 0.72f).coerceAtLeast(0.22f), 0.28f),
            onPrimaryContainer = hslColor(hue, (primarySat * 0.70f).coerceAtMost(0.75f), 0.90f),
            inversePrimary = hslColor(hue, primarySat.coerceAtMost(0.80f), 0.40f),
            secondary = hslColor(hue, mutedSat, 0.76f),
            onSecondary = hslColor(hue, mutedSat, 0.16f),
            secondaryContainer = hslColor(hue, (mutedSat * 0.85f).coerceAtLeast(0.10f), 0.24f),
            onSecondaryContainer = hslColor(hue, (mutedSat * 0.70f).coerceAtMost(0.25f), 0.90f),
            tertiary = hslColor(tertiaryHue, tertiarySat, 0.74f),
            onTertiary = hslColor(tertiaryHue, tertiarySat.coerceAtMost(0.50f), 0.14f),
            tertiaryContainer = hslColor(tertiaryHue, (tertiarySat * 0.65f).coerceAtLeast(0.20f), 0.27f),
            onTertiaryContainer = hslColor(tertiaryHue, (tertiarySat * 0.65f).coerceAtMost(0.70f), 0.90f),
            background = hslColor(hue, neutralSat, 0.085f),
            onBackground = hslColor(hue, neutralSat * 0.5f, 0.92f),
            surface = hslColor(hue, neutralSat, 0.085f),
            onSurface = hslColor(hue, neutralSat * 0.5f, 0.92f),
            surfaceVariant = hslColor(hue, neutralSat * 1.1f, 0.18f),
            onSurfaceVariant = hslColor(hue, neutralSat * 0.7f, 0.76f),
            outline = hslColor(hue, neutralSat * 0.9f, 0.42f),
            outlineVariant = hslColor(hue, neutralSat * 0.9f, 0.24f),
            surfaceContainerLowest = hslColor(hue, neutralSat, 0.06f),
            surfaceContainerLow = hslColor(hue, neutralSat, 0.105f),
            surfaceContainer = hslColor(hue, neutralSat, 0.13f),
            surfaceContainerHigh = hslColor(hue, neutralSat, 0.16f),
            surfaceContainerHighest = hslColor(hue, neutralSat, 0.19f),
        )
    } else {
        val primarySat = sat.coerceIn(0.35f, 0.85f)
        val tertiarySat = sat.coerceIn(0.28f, 0.70f)
        lightColorScheme(
            primary = hslColor(hue, primarySat, 0.40f),
            onPrimary = Color.White,
            primaryContainer = hslColor(hue, (primarySat * 0.68f).coerceAtLeast(0.24f), 0.88f),
            onPrimaryContainer = hslColor(hue, primarySat.coerceAtMost(0.70f), 0.16f),
            inversePrimary = hslColor(hue, primarySat, 0.74f),
            secondary = hslColor(hue, mutedSat, 0.36f),
            onSecondary = Color.White,
            secondaryContainer = hslColor(hue, (mutedSat * 0.85f).coerceAtLeast(0.10f), 0.89f),
            onSecondaryContainer = hslColor(hue, mutedSat, 0.16f),
            tertiary = hslColor(tertiaryHue, tertiarySat, 0.38f),
            onTertiary = Color.White,
            tertiaryContainer = hslColor(tertiaryHue, (tertiarySat * 0.60f).coerceAtLeast(0.20f), 0.88f),
            onTertiaryContainer = hslColor(tertiaryHue, tertiarySat.coerceAtMost(0.65f), 0.16f),
            background = hslColor(hue, neutralSat * 0.6f, 0.975f),
            onBackground = hslColor(hue, neutralSat * 0.5f, 0.11f),
            surface = hslColor(hue, neutralSat * 0.6f, 0.975f),
            onSurface = hslColor(hue, neutralSat * 0.5f, 0.11f),
            surfaceVariant = hslColor(hue, neutralSat * 0.9f, 0.90f),
            onSurfaceVariant = hslColor(hue, neutralSat * 0.7f, 0.30f),
            outline = hslColor(hue, neutralSat * 0.8f, 0.50f),
            outlineVariant = hslColor(hue, neutralSat * 0.8f, 0.78f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = hslColor(hue, neutralSat * 0.6f, 0.955f),
            surfaceContainer = hslColor(hue, neutralSat * 0.65f, 0.935f),
            surfaceContainerHigh = hslColor(hue, neutralSat * 0.7f, 0.91f),
            surfaceContainerHighest = hslColor(hue, neutralSat * 0.75f, 0.885f),
        )
    }
}

private fun rgbToHsl(argb: Int): Triple<Float, Float, Float> {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val l = (cMax + cMin) / 2f
    val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
    val h = when {
        delta == 0f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return Triple(h, s, l)
}

private fun hslColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
    )
}
