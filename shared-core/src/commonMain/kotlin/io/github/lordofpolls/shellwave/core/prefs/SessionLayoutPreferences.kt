package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit


private const val KEY_FULL_WIDTH_TERMINAL = "full_width_terminal"
private const val KEY_HIDE_KEY_BAR_WITH_KEYBOARD = "hide_key_bar_with_keyboard"
private const val KEY_COMPOSER_RAW_TIP_DISMISSED = "composer_raw_tip_dismissed"
private const val KEY_DEFAULT_KEY_BAR_DECK = "default_key_bar_deck"
private const val KEY_READABLE_FONT_SIZE_SP = "readable_output_font_size_sp"

const val DEFAULT_READABLE_FONT_SIZE_SP = 15
val READABLE_FONT_SIZE_RANGE = 12..20

enum class DefaultKeyBarDeck(val label: String) {
    AGENT("Agent"),
    SHELL("Shell"),
}

/**
 * Whether the terminal takes the whole wide/unfolded window. Two panes are a choice, never a tax:
 * `tmux` splits, `htop` and long log lines all want every column the unfolded screen has.
 */
object SessionLayoutPreferences {
    fun getFullWidthTerminal(store: KeyValueStore): Boolean =
        store
            .getBoolean(KEY_FULL_WIDTH_TERMINAL, false)

    fun setFullWidthTerminal(store: KeyValueStore, fullWidth: Boolean) {
        store
            .putBoolean(KEY_FULL_WIDTH_TERMINAL, fullWidth)
    }

    fun getHideKeyBarWithKeyboard(store: KeyValueStore): Boolean =
        store
            .getBoolean(KEY_HIDE_KEY_BAR_WITH_KEYBOARD, false)

    fun setHideKeyBarWithKeyboard(store: KeyValueStore, hide: Boolean) {
        store
            .edit { putBoolean(KEY_HIDE_KEY_BAR_WITH_KEYBOARD, hide) }
    }

    fun isComposerRawTipDismissed(store: KeyValueStore): Boolean =
        store
            .getBoolean(KEY_COMPOSER_RAW_TIP_DISMISSED, false)

    fun setComposerRawTipDismissed(store: KeyValueStore, dismissed: Boolean) {
        store
            .edit { putBoolean(KEY_COMPOSER_RAW_TIP_DISMISSED, dismissed) }
    }

    fun getDefaultKeyBarDeck(store: KeyValueStore): DefaultKeyBarDeck {
        val stored = store
            .getString(KEY_DEFAULT_KEY_BAR_DECK, null)
        return DefaultKeyBarDeck.entries.firstOrNull { it.name == stored } ?: DefaultKeyBarDeck.AGENT
    }

    fun setDefaultKeyBarDeck(store: KeyValueStore, deck: DefaultKeyBarDeck) {
        store
            .edit { putString(KEY_DEFAULT_KEY_BAR_DECK, deck.name) }
    }

    fun getReadableFontSizeSp(store: KeyValueStore): Int =
        store
            .getInt(KEY_READABLE_FONT_SIZE_SP, DEFAULT_READABLE_FONT_SIZE_SP)
            .coerceIn(READABLE_FONT_SIZE_RANGE)

    fun setReadableFontSizeSp(store: KeyValueStore, fontSizeSp: Int) {
        store
            .edit { putInt(KEY_READABLE_FONT_SIZE_SP, fontSizeSp.coerceIn(READABLE_FONT_SIZE_RANGE)) }
    }
}
