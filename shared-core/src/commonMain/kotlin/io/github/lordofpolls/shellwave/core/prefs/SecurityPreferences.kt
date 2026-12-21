package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit


enum class AppLockTimeout(val label: String, val durationMs: Long) {
    IMMEDIATE("Immediately", 0L),
    ONE_MINUTE("1 min", 60_000L),
    FIVE_MINUTES("5 min", 5 * 60_000L),
}

private const val KEY_HIDE_IN_RECENTS = "security_hide_in_recents"
private const val KEY_APP_LOCK_ENABLED = "security_app_lock"
private const val KEY_APP_LOCK_TIMEOUT = "security_app_lock_timeout"

/**
 * Pure timeout decision helper so background lock grace intervals are JVM-testable.
 */
fun shouldLockApp(
    enabled: Boolean,
    backgroundedAtMs: Long?,
    nowMs: Long,
    timeoutMs: Long,
): Boolean {
    if (!enabled || backgroundedAtMs == null) return false
    if (timeoutMs <= 0L) return true
    return (nowMs - backgroundedAtMs) >= timeoutMs
}

object SecurityPreferences {
    fun isHideInRecentsEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_HIDE_IN_RECENTS, false)

    fun setHideInRecentsEnabled(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_HIDE_IN_RECENTS, enabled) }
    }

    fun isAppLockEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_APP_LOCK_ENABLED, false)

    fun setAppLockEnabled(store: KeyValueStore, enabled: Boolean) {
        store.edit { putBoolean(KEY_APP_LOCK_ENABLED, enabled) }
    }

    fun getAppLockTimeout(store: KeyValueStore): AppLockTimeout {
        val raw = store.getString(KEY_APP_LOCK_TIMEOUT, null)
        return raw?.let { runCatching { AppLockTimeout.valueOf(it) }.getOrNull() }
            ?: AppLockTimeout.ONE_MINUTE
    }

    fun setAppLockTimeout(store: KeyValueStore, timeout: AppLockTimeout) {
        store.edit { putString(KEY_APP_LOCK_TIMEOUT, timeout.name) }
    }

}
