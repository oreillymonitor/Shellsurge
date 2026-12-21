package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.edit

private const val KEY_PINNED_SCRIPT_IDS = "widget_pinned_script_ids"
private const val KEY_QS_TILE_SCRIPT_ID = "qs_tile_script_id"
private const val KEY_WOL_TILE_HOST_ID = "wol_tile_host_id"

object WidgetPreferences {
    fun pinnedScriptIds(store: KeyValueStore): Set<Long> =
        store.getStringSet(KEY_PINNED_SCRIPT_IDS, emptySet())
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    fun isPinned(store: KeyValueStore, scriptId: Long): Boolean = scriptId in pinnedScriptIds(store)

    fun setPinned(store: KeyValueStore, scriptId: Long, pinned: Boolean) {
        val current = pinnedScriptIds(store).toMutableSet()
        if (pinned) current += scriptId else current -= scriptId
        store.putStringSet(KEY_PINNED_SCRIPT_IDS, current.map { it.toString() }.toSet())
    }

    fun qsTileScriptId(store: KeyValueStore): Long? {
        val id = store.getLong(KEY_QS_TILE_SCRIPT_ID, -1L)
        return id.takeIf { it >= 0 }
    }

    fun setQsTileScriptId(store: KeyValueStore, scriptId: Long?) {
        if (scriptId == null) store.remove(KEY_QS_TILE_SCRIPT_ID) else store.putLong(
            KEY_QS_TILE_SCRIPT_ID,
            scriptId
        )
    }

    fun wolTileHostId(store: KeyValueStore): Long? {
        val id = store.getLong(KEY_WOL_TILE_HOST_ID, -1L)
        return id.takeIf { it >= 0 }
    }

    fun setWolTileHostId(store: KeyValueStore, hostId: Long?) {
        store.edit {
            if (hostId == null) remove(KEY_WOL_TILE_HOST_ID) else putLong(
                KEY_WOL_TILE_HOST_ID,
                hostId
            )
        }
    }
}
