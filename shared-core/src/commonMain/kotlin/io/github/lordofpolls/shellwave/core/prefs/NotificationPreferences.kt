package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit


enum class OutputIdleDelay(val seconds: Int, val label: String) {
    FAST_3S(3, "3s"),
    NORMAL_5S(5, "5s"),
    RELAXED_10S(10, "10s"),
    EXPLICIT_ONLY(0, "OSC only"),
}

enum class NotificationFilter(val label: String) {
    ALL("All"),
    IMPORTANT_ONLY("Important"),
    APPROVALS_ONLY("Approvals"),
}

private const val KEY_COMMAND_NOTIFY_ENABLED = "notify_command_output"
private const val KEY_OUTPUT_IDLE_DELAY = "notify_output_idle_delay"
private const val KEY_NOTIFY_ACTIVE_TAB = "notify_output_active_tab"
private const val KEY_AUTO_DIGEST_ON_RETURN = "notify_auto_digest_on_return"
private const val KEY_NOTIFICATION_FILTER = "notify_output_filter"

/**
 * Synchronous SharedPreferences backing for interactive command/output notifications so background
 * SSH reader threads and Compose settings stay in lockstep via [sharedPrefs] and [rememberPrefState].
 */
object NotificationPreferences {
    fun isCommandNotifyEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_COMMAND_NOTIFY_ENABLED, true)

    fun setCommandNotifyEnabled(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_COMMAND_NOTIFY_ENABLED, enabled) }
    }

    fun getIdleDelay(store: KeyValueStore): OutputIdleDelay {
        val stored = store.getString(KEY_OUTPUT_IDLE_DELAY, null)
        return stored?.let { runCatching { OutputIdleDelay.valueOf(it) }.getOrNull() }
            ?: OutputIdleDelay.NORMAL_5S
    }

    fun setIdleDelay(store: KeyValueStore, delay: OutputIdleDelay) {
        store.edit { putString(KEY_OUTPUT_IDLE_DELAY, delay.name) }
    }

    fun isNotifyOnActiveTab(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_NOTIFY_ACTIVE_TAB, false)

    fun setNotifyOnActiveTab(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_NOTIFY_ACTIVE_TAB, enabled) }
    }

    fun isAutoDigestOnReturn(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_AUTO_DIGEST_ON_RETURN, true)

    fun setAutoDigestOnReturn(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_AUTO_DIGEST_ON_RETURN, enabled) }
    }

    fun getNotificationFilter(store: KeyValueStore): NotificationFilter {
        val stored = store.getString(KEY_NOTIFICATION_FILTER, null)
        return stored?.let { runCatching { NotificationFilter.valueOf(it) }.getOrNull() }
            ?: NotificationFilter.ALL
    }

    fun setNotificationFilter(store: KeyValueStore, filter: NotificationFilter) {
        store.edit { putString(KEY_NOTIFICATION_FILTER, filter.name) }
    }

    fun shouldNotifyForOutcome(
        filter: NotificationFilter,
        isResponseNeeded: Boolean,
        isError: Boolean,
    ): Boolean = when (filter) {
        NotificationFilter.ALL -> true
        NotificationFilter.IMPORTANT_ONLY -> isResponseNeeded || isError
        NotificationFilter.APPROVALS_ONLY -> isResponseNeeded
    }
}
