package io.github.lordofpolls.shellwave.platform

import kotlinx.coroutines.flow.StateFlow

/** Host appearance signals for "follow system" theming (contracts/platform-interfaces.md §9). */
interface SystemAppearanceProvider {
    val isSystemDark: StateFlow<Boolean>

    /** Optional host accent colour as packed ARGB; null where unavailable. */
    val systemAccentColorArgb: StateFlow<Int?>

    /** Host UI sans-serif font family name, if discoverable; null falls back to Compose default. */
    fun systemUiFontFamily(): String?
}
