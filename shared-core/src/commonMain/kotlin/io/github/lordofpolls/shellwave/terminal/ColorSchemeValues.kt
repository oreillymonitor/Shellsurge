package io.github.lordofpolls.shellwave.terminal

import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity

internal const val ANSI_COLOR_COUNT = 16

/**
 * Pure colour-value helpers and committed builtin palette data, shared between
 * :app (engine application) and :shared-ui (scheme harmonization/editor) since
 * T014. Engine-touching application code stays in :app's TerminalColorSchemes.kt.
 */
/** A strict subset of `TerminalColors.tryParseColor`, so anything this accepts parses engine-side. */
private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

/**
 * [TerminalColors.tryParseColor] is a silent no-op on bad input, so without a check on this side a
 * typo looks accepted while doing nothing. Callers must reject a `null` visibly.
 */
fun parseHexColorOrNull(text: String): Int? {
    if (!HEX_COLOR_REGEX.matches(text)) return null
    return 0xFF000000.toInt() or text.substring(1).toInt(16)
}

fun Int.toHexColorString(): String = "#%06X".format(this and 0xFFFFFF)

private fun String.hexToColorInt(): Int = 0xFF000000.toInt() or substring(1).toInt(16)

fun ColorSchemeEntity.ansiColors(): IntArray =
    ansiColorsCsv.split(",").map { it.hexToColorInt() }.toIntArray()

internal fun ansiColorsCsv(colors: IntArray): String {
    require(colors.size == ANSI_COLOR_COUNT) { "Expected $ANSI_COLOR_COUNT ANSI colours, got ${colors.size}" }
    return colors.joinToString(",") { it.toHexColorString() }
}

/** Stored opaque; the overlay's translucency is applied here, not baked into the saved value. */
fun ColorSchemeEntity.selectionHighlightColor(): Int = (0x66 shl 24) or (selection and 0x00FFFFFF)

/**
 * Exists so [BuiltInColorSchemeContrastTest] can read the committed values instead of a hand-copied
 * duplicate. Touching [BuiltInColorSchemes] from a plain JVM test throws
 * `ExceptionInInitializerError` - Kotlin initializes every property of an `object` together, and
 * GRUVBOX's cursor reaches `android.graphics.Color` through [autoCursorColorFor], unmocked
 * off-device. [BuiltInColorSchemes] builds its foreground/background from this map, so there is one
 * committed value per scheme.
 */
data class ForegroundBackground(val foreground: Int, val background: Int)

/** Keyed by the same scheme name `BuiltInColorSchemes` uses - see [ForegroundBackground] for why this is separate. */
val BUILT_IN_SCHEME_FOREGROUND_BACKGROUND: Map<String, ForegroundBackground> =
    mapOf(
        "Solarized Dark" to ForegroundBackground(
            foreground = 0xFF839496.toInt(),
            background = 0xFF002B36.toInt()
        ),
        "Solarized Light" to ForegroundBackground(
            foreground = 0xFF657B83.toInt(),
            background = 0xFFFDF6E3.toInt()
        ),
        "Gruvbox" to ForegroundBackground(
            foreground = 0xFFEBDBB2.toInt(),
            background = 0xFF282828.toInt()
        ),
        "Nord" to ForegroundBackground(
            foreground = 0xFFD8DEE9.toInt(),
            background = 0xFF2E3440.toInt()
        ),
        "Dracula" to ForegroundBackground(
            foreground = 0xFFF8F8F2.toInt(),
            background = 0xFF282A36.toInt()
        ),
        "Tango" to ForegroundBackground(
            foreground = 0xFFFFFFFF.toInt(),
            background = 0xFF000000.toInt()
        ),
        "Campbell" to ForegroundBackground(
            foreground = 0xFFCCCCCC.toInt(),
            background = 0xFF0C0C0C.toInt()
        ),
        "Catppuccin Mocha" to ForegroundBackground(
            foreground = 0xFFCDD6F4.toInt(),
            background = 0xFF1E1E2E.toInt()
        ),
        "Catppuccin Latte" to ForegroundBackground(
            foreground = 0xFF4C4F69.toInt(),
            background = 0xFFEFF1F5.toInt()
        ),
        "Tokyo Night" to ForegroundBackground(
            foreground = 0xFFC0CAF5.toInt(),
            background = 0xFF1A1B26.toInt()
        ),
        "Tokyo Night Storm" to ForegroundBackground(
            foreground = 0xFFC0CAF5.toInt(),
            background = 0xFF24283B.toInt()
        ),
        "One Dark" to ForegroundBackground(
            foreground = 0xFFABB2BF.toInt(),
            background = 0xFF282C34.toInt()
        ),
        "Kanagawa" to ForegroundBackground(
            foreground = 0xFFDCD7BA.toInt(),
            background = 0xFF1F1F28.toInt()
        ),
        "Rosé Pine" to ForegroundBackground(
            foreground = 0xFFE0DEF4.toInt(),
            background = 0xFF191724.toInt()
        ),
        "Rosé Pine Dawn" to ForegroundBackground(
            foreground = 0xFF575279.toInt(),
            background = 0xFFFAF4ED.toInt()
        ),
        "Everforest Dark" to ForegroundBackground(
            foreground = 0xFFD3C6AA.toInt(),
            background = 0xFF2D353B.toInt()
        ),
        "Monokai Pro" to ForegroundBackground(
            foreground = 0xFFFCFCFA.toInt(),
            background = 0xFF2D2A2E.toInt()
        ),
        "GitHub Dark" to ForegroundBackground(
            foreground = 0xFFE6EDF3.toInt(),
            background = 0xFF0D1117.toInt()
        ),
        "GitHub Light" to ForegroundBackground(
            foreground = 0xFF1F2328.toInt(),
            background = 0xFFFFFFFF.toInt()
        ),
        "Gruvbox Light" to ForegroundBackground(
            foreground = 0xFF3C3836.toInt(),
            background = 0xFFFBF1C7.toInt()
        ),
        "Ayu Dark" to ForegroundBackground(
            foreground = 0xFFBFBDB6.toInt(),
            background = 0xFF0B0E14.toInt()
        ),
        "OLED Black" to ForegroundBackground(
            foreground = 0xFFE6EDF3.toInt(),
            background = 0xFF000000.toInt()
        ),
        "Amber CRT" to ForegroundBackground(
            foreground = 0xFFFFB000.toInt(),
            background = 0xFF0A0804.toInt()
        ),
        "Green CRT" to ForegroundBackground(
            foreground = 0xFF33FF66.toInt(),
            background = 0xFF040A06.toInt()
        ),
    )
