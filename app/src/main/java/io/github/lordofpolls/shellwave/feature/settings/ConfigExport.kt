package io.github.lordofpolls.shellwave.feature.settings

import android.content.Context
import android.net.Uri
import io.github.lordofpolls.shellwave.core.db.ShellwaveDatabase
import io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences
import io.github.lordofpolls.shellwave.core.prefs.AutomationPreferences
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences
import io.github.lordofpolls.shellwave.core.prefs.SessionLayoutPreferences
import io.github.lordofpolls.shellwave.core.prefs.WidgetPreferences
import io.github.lordofpolls.shellwave.platform.keyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant

/**
 * Android shell for config export (T050): gathers rows + the allowlisted settings map and
 * delegates the document build to shared-core's `buildConfigExport`, then writes it to the
 * user-chosen SAF document. The pure builder lives in `:shared-core` so Linux Desktop
 * produces byte-compatible exports.
 */
class AndroidConfigExporter
constructor(
    private val context: Context,
    private val db: ShellwaveDatabase,
) {
    suspend fun writeTo(uri: Uri) {
        withContext(Dispatchers.IO) {
            val hosts = db.hostDao().observeAll().first()
            val json =
                buildConfigExport(
                    hosts = hosts,
                    credentials = db.credentialDao().observeAll().first(),
                    portForwards = hosts.flatMap { db.portForwardDao().getForHost(it.id) },
                    scripts = db.scriptDao().observeAll().first(),
                    terminalProfiles = db.terminalProfileDao().getAll(),
                    colorSchemes = db.colorSchemeDao().getAll(),
                    keyBarLayouts = db.keyBarLayoutDao().getAll(),
                    settings = settings(),
                    exportedAt = Instant.now().toString(),
                )
            // "wt" truncates: CreateDocument can hand back a file the user already had.
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(json.toByteArray())
            } ?: throw IOException("Could not open the chosen file for writing")
        }
    }

    /**
     * Read one setting at a time. Dumping the `SharedPreferences` map would be shorter and
     * would also carry `automation_token`, the one preference that is a credential.
     */
    private fun settings(): Map<String, Any?> =
        mapOf(
            "themeMode" to AppearancePreferences.getThemeMode(context.keyValueStore()).name,
            "colourTheme" to AppearancePreferences.getColourTheme(context.keyValueStore()).name,
            "exactSchemeColours" to AppearancePreferences.getExactSchemeColours(context.keyValueStore()),
            "bellMode" to BellPreferences.get(context.keyValueStore()).name,
            "fullWidthTerminal" to SessionLayoutPreferences.getFullWidthTerminal(context.keyValueStore()),
            "hideKeyBarWithKeyboard" to SessionLayoutPreferences.getHideKeyBarWithKeyboard(context.keyValueStore()),
            "reachabilityEnabled" to ReachabilityPreferences.isEnabled(context.keyValueStore()),
            "reachabilityInterval" to ReachabilityPreferences.interval(context.keyValueStore()).name,
            "reachabilityAllowsMetered" to ReachabilityPreferences.allowsMetered(context.keyValueStore()),
            "automationEnabled" to AutomationPreferences.isEnabled(context.keyValueStore()),
            "widgetPinnedScriptIds" to WidgetPreferences.pinnedScriptIds(context.keyValueStore()).sorted(),
            "quickSettingsTileScriptId" to WidgetPreferences.qsTileScriptId(context.keyValueStore()),
        )
}
