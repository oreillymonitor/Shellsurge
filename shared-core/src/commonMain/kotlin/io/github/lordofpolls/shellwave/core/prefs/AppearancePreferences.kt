package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore


enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class ColourTheme { DYNAMIC, SCHEMATIC, NOTHING, AMBER, PHOSPHOR }



private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_DYNAMIC_COLOR = "dynamic_color"
private const val KEY_COLOUR_THEME = "colour_theme"
private const val KEY_EXACT_SCHEME_COLOURS = "exact_scheme_colours"

/** Shares [PREFS_NAME] with [BellPreferences]/[SessionLayoutPreferences]. */
object AppearancePreferences {
    fun getThemeMode(store: KeyValueStore): ThemeMode {
        val stored = store
            .getString(KEY_THEME_MODE, null)
        return stored?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(store: KeyValueStore, mode: ThemeMode) {
        store
            .putString(KEY_THEME_MODE, mode.name)
    }

    fun getColourTheme(store: KeyValueStore): ColourTheme {
        val prefs = store
        val stored = prefs.getString(KEY_COLOUR_THEME, null)
        return stored?.let { runCatching { ColourTheme.valueOf(it) }.getOrNull() }
            // Pre-1.8 devices only ever wrote the boolean; honour it until they pick explicitly.
            ?: if (prefs.getBoolean(KEY_DYNAMIC_COLOR, true)) ColourTheme.DYNAMIC else ColourTheme.SCHEMATIC
    }

    fun setColourTheme(store: KeyValueStore, theme: ColourTheme) {
        store.putString(KEY_COLOUR_THEME, theme.name)
    }

    /** `true` means exact/unharmonized. */
    fun getExactSchemeColours(store: KeyValueStore): Boolean =
        store
            .getBoolean(KEY_EXACT_SCHEME_COLOURS, false)

    fun setExactSchemeColours(store: KeyValueStore, enabled: Boolean) {
        store
            .putBoolean(KEY_EXACT_SCHEME_COLOURS, enabled)
    }
}
