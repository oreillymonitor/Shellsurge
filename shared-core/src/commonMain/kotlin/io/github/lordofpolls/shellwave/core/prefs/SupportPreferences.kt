package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore


private const val KEY_USE_COUNT = "support_use_count"
private const val KEY_PROMPT_SETTLED = "support_prompt_settled"

private const val PROMPT_AT_USE = 20

/**
 * A local tally of connections and script runs, so the donation prompt can be offered
 */
object SupportPreferences {
    fun recordUse(store: KeyValueStore) {
        val prefs = store
        if (prefs.getBoolean(KEY_PROMPT_SETTLED, false)) return
        prefs.putInt(KEY_USE_COUNT, prefs.getInt(KEY_USE_COUNT, 0) + 1)
    }

    fun shouldPrompt(store: KeyValueStore): Boolean {
        val prefs = store
        return !prefs.getBoolean(KEY_PROMPT_SETTLED, false) &&
            prefs.getInt(KEY_USE_COUNT, 0) >= PROMPT_AT_USE
    }

    fun markPromptSettled(store: KeyValueStore) {
        store.putBoolean(KEY_PROMPT_SETTLED, true)
    }

}
