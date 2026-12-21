package io.github.lordofpolls.shellwave.platform

/**
 * Platform key/value persistence (T010, contracts/platform-interfaces.md). Replaces
 * direct SharedPreferences calls in core/prefs: Android backs this with
 * SharedPreferences, Linux desktop with an atomic JSON file under
 * `$XDG_CONFIG_HOME/shellsurge/prefs.json`.
 *
 * Invariants: writes are thread-safe and durable; secrets MUST NOT be stored here
 * (they belong in the credential vault behind MasterKeyProvider).
 */
interface KeyValueStore {
    fun getString(key: String, default: String?): String?
    fun putString(key: String, value: String?)

    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)

    fun getInt(key: String, default: Int): Int
    fun putInt(key: String, value: Int)

    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)

    fun remove(key: String)
    fun clear()
}
