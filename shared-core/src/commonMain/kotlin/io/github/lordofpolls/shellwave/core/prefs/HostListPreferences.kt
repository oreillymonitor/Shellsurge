package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit


enum class HostSort(val label: String) {
    ALPHABETICAL("Alphabetical"),
    RECENT("Recently used"),
    MOST_USED("Most used"),
    MANUAL("Manual"),
}

private const val KEY_HOST_SORT = "host_sort"

object HostListPreferences {
    fun sort(store: KeyValueStore): HostSort {
        val stored = store.getString(KEY_HOST_SORT, null)
        return stored?.let { runCatching { HostSort.valueOf(it) }.getOrNull() }
            ?: HostSort.ALPHABETICAL
    }

    fun setSort(store: KeyValueStore, sort: HostSort) {
        store.edit { putString(KEY_HOST_SORT, sort.name) }
    }

}
