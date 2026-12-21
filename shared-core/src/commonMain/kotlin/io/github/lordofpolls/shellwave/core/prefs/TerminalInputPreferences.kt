package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit


private const val KEY_KEYBOARD_ENHANCED_INPUT = "keyboard_enhanced_input"

/**
 * Whether the soft keyboard in the terminal allows native typing enhancements
 * (autocorrect, spellcheck, suggestions strip, swipe typing, and voice dictation).
 *
 * When false, the input field uses KeyboardType.PasswordVisible to prevent the IME
 * from learning or offering suggestions. Defaults to true.
 */
object TerminalInputPreferences {
    fun getKeyboardEnhancedInput(store: KeyValueStore): Boolean =
        store
            .getBoolean(KEY_KEYBOARD_ENHANCED_INPUT, true)

    fun setKeyboardEnhancedInput(store: KeyValueStore, enabled: Boolean) {
        store.edit {
            putBoolean(KEY_KEYBOARD_ENHANCED_INPUT, enabled)
        }
    }
}
