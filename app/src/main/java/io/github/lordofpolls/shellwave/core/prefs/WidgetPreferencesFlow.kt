package io.github.lordofpolls.shellwave.core.prefs

import android.content.Context
import android.content.SharedPreferences
import io.github.lordofpolls.shellwave.platform.keyValueStore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Android observation glue for [WidgetPreferences.pinnedScriptIds]: re-emits on any
 * SharedPreferences change to the pinned-ids key. The storage logic itself lives in
 * :shared-core (T011) behind KeyValueStore.
 */
fun pinnedScriptIdsFlow(context: Context): Flow<Set<Long>> = callbackFlow {
    val prefs = sharedPrefs(context)
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "widget_pinned_script_ids") {
            trySend(WidgetPreferences.pinnedScriptIds(context.keyValueStore()))
        }
    }
    prefs.registerOnSharedPreferenceChangeListener(listener)
    send(WidgetPreferences.pinnedScriptIds(context.keyValueStore()))
    awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
}
