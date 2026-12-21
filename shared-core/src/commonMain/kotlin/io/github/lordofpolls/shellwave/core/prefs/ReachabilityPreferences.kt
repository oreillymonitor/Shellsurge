package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore

import io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences.allowsMetered
import io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences.isEnabled

/**
 * A fixed set and not a free-text field: every value here is a promise about how often this app
 * touches the network, and a promise is easier to keep when it comes from a short list.
 */
enum class ReachabilityInterval(val millis: Long, val label: String) {
    THIRTY_SECONDS(30_000, "Every 30 seconds"),
    ONE_MINUTE(60_000, "Every minute"),
    FIVE_MINUTES(300_000, "Every 5 minutes"),
    FIFTEEN_MINUTES(900_000, "Every 15 minutes"),
}

private const val KEY_REACHABILITY_ENABLED = "reachability_enabled"
private const val KEY_REACHABILITY_INTERVAL = "reachability_interval"
private const val KEY_REACHABILITY_METERED = "reachability_metered"

/**
 * Every default here is the quiet one. This app produces no network traffic beyond the SSH
 * connections the user initiates, and a background poller is the most obvious way to break that. So
 * the feature is off until asked for ([isEnabled] defaults false), and once on it stays off metered
 * networks unless asked again ([allowsMetered] defaults false). A user who never opens Settings
 * never emits a packet they did not ask for.
 */
object ReachabilityPreferences {
    fun isEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_REACHABILITY_ENABLED, false)

    fun setEnabled(store: KeyValueStore, enabled: Boolean) {
        store.putBoolean(KEY_REACHABILITY_ENABLED, enabled)
    }

    fun interval(store: KeyValueStore): ReachabilityInterval {
        val stored = store.getString(KEY_REACHABILITY_INTERVAL, null)
        return stored?.let { runCatching { ReachabilityInterval.valueOf(it) }.getOrNull() }
            ?: ReachabilityInterval.ONE_MINUTE
    }

    fun setInterval(store: KeyValueStore, interval: ReachabilityInterval) {
        store.putString(KEY_REACHABILITY_INTERVAL, interval.name)
    }

    /** Whether probing may continue on a metered connection. Defaults to false - see this object's doc. */
    fun allowsMetered(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_REACHABILITY_METERED, false)

    fun setAllowsMetered(store: KeyValueStore, allowed: Boolean) {
        store.putBoolean(KEY_REACHABILITY_METERED, allowed)
    }

}
