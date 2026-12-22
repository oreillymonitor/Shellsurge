package io.github.lordofpolls.shellwave.platform

import android.content.Context
import android.content.SharedPreferences

/**
 * The app-wide preferences file every prefs object has always shared. Platform
 * entry points (and, during the transition, Android call sites) obtain their
 * [KeyValueStore] here; the desktop entry point uses DesktopKeyValueStore instead.
 */
fun Context.keyValueStore(): KeyValueStore =
    AndroidKeyValueStore(getSharedPreferences("shellwave_prefs", Context.MODE_PRIVATE))

/** Android [KeyValueStore] backed by SharedPreferences (the pre-port behaviour). */
class AndroidKeyValueStore(
    private val prefs: SharedPreferences,
) : KeyValueStore {
    override fun getString(key: String, default: String?): String? =
        prefs.getString(key, default)

    override fun putString(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        prefs.getStringSet(key, default)?.toSet().orEmpty()

    override fun putStringSet(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
