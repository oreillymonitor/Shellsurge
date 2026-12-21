package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit

enum class NanoModelTier(val label: String, val preferenceValue: Int) {
    FULL("Full", 2), // ML Kit ModelPreference.FULL
    FAST("Fast", 1), // ML Kit ModelPreference.FAST
}

enum class NanoReleaseChannel(val label: String, val stageValue: Int) {
    STABLE("Stable", 0), // ML Kit ModelReleaseStage.STABLE
    PREVIEW("Preview", 1) // ML Kit ModelReleaseStage.PREVIEW
}

private const val KEY_NANO_MODEL_TIER = "nano_model_tier"
private const val KEY_NANO_RELEASE_CHANNEL = "nano_release_channel"
private const val KEY_NANO_THINKING_MODE = "nano_thinking_mode"
private const val KEY_NANO_WARMUP_ENABLED = "nano_warmup_enabled"

/**
 * Preferences controlling Android AICore / Gemini Nano model selection and runtime tuning.
 */
object NanoModelPreferences {
    fun getModelTier(store: KeyValueStore): NanoModelTier {
        val raw = store.getString(KEY_NANO_MODEL_TIER, null)
        return raw?.let { runCatching { NanoModelTier.valueOf(it) }.getOrNull() } ?: NanoModelTier.FULL
    }

    fun setModelTier(store: KeyValueStore, tier: NanoModelTier) {
        store.edit { putString(KEY_NANO_MODEL_TIER, tier.name) }
    }

    fun getReleaseChannel(store: KeyValueStore): NanoReleaseChannel {
        val raw = store.getString(KEY_NANO_RELEASE_CHANNEL, null)
        return raw?.let { runCatching { NanoReleaseChannel.valueOf(it) }.getOrNull() }
            ?: NanoReleaseChannel.STABLE
    }

    fun setReleaseChannel(store: KeyValueStore, channel: NanoReleaseChannel) {
        store.edit { putString(KEY_NANO_RELEASE_CHANNEL, channel.name) }
    }

    fun isThinkingModeEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_NANO_THINKING_MODE, false)

    fun setThinkingModeEnabled(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_NANO_THINKING_MODE, enabled) }
    }

    fun isWarmupEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_NANO_WARMUP_ENABLED, true)

    fun setWarmupEnabled(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_NANO_WARMUP_ENABLED, enabled) }
    }
}
