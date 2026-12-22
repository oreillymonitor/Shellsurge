package io.github.lordofpolls.shellwave.feature.settings

import android.content.Context
import android.net.Uri
import androidx.glance.appwidget.updateAll
import io.github.lordofpolls.shellwave.core.db.ShellwaveDatabase
import io.github.lordofpolls.shellwave.feature.glance.ScriptWidget
import io.github.lordofpolls.shellwave.platform.keyValueStore
import kotlinx.coroutines.Dispatchers
import androidx.room.withTransaction
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Android shell for config import (T050): reads the chosen SAF document and delegates
 * parse+restore to shared-core's `ConfigImporter`, then refreshes the script widget
 * (the pinned ids may have changed underneath it).
 */
class AndroidConfigImporter
constructor(
    private val context: Context,
    private val db: ShellwaveDatabase,
) {
    suspend fun readFrom(uri: Uri): ConfigImportSummary =
        withContext(Dispatchers.IO) {
            val text =
                context.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: throw IOException("Could not open the chosen file for reading")
            val summary = db.withTransaction {
                ConfigImporter(db, context.keyValueStore()).importFromJson(text)
            }
            ScriptWidget().updateAll(context)
            summary
        }
}
