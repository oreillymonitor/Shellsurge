package io.github.lordofpolls.shellwave.feature.glance

import io.github.lordofpolls.shellwave.di.appContainer

import io.github.lordofpolls.shellwave.di.AndroidAppContainer

import io.github.lordofpolls.shellwave.platform.keyValueStore

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.lordofpolls.shellwave.core.db.dao.ScriptDao
import io.github.lordofpolls.shellwave.core.prefs.WidgetPreferences
import io.github.lordofpolls.shellwave.service.ScriptTriggerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

// A QS tile can be tapped from the lock screen panel, hence unlockAndRun around the trigger.
class ScriptTileService : TileService() {

    private val container: AndroidAppContainer by lazy { appContainer() }

    private val scriptDao: ScriptDao by lazy { container.scriptDao }

    private val scope = CoroutineScope(Dispatchers.Main.immediate + Job())

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val scriptId = WidgetPreferences.qsTileScriptId(this.keyValueStore()) ?: return
        unlockAndRun {
            ScriptTriggerService.start(this, scriptId)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val scriptId = WidgetPreferences.qsTileScriptId(this.keyValueStore())
        if (scriptId == null) {
            tile.label = "ShellSurge"
            tile.subtitle = "No script chosen"
            tile.state = Tile.STATE_UNAVAILABLE
            tile.updateTile()
            return
        }
        scope.launch {
            val script = scriptDao.getById(scriptId)
            tile.label = script?.name ?: "ShellSurge"
            tile.subtitle = if (script == null) "Script deleted" else null
            tile.state = if (script != null) Tile.STATE_ACTIVE else Tile.STATE_UNAVAILABLE
            tile.updateTile()
        }
    }
}
