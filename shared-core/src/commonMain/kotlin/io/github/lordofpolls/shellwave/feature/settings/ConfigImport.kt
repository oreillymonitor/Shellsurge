package io.github.lordofpolls.shellwave.feature.settings

import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.db.ShellwaveDatabase
import io.github.lordofpolls.shellwave.core.db.dao.ColorSchemeDao
import io.github.lordofpolls.shellwave.core.db.dao.TerminalProfileDao
import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.KeyBarLayoutEntity
import io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity
import io.github.lordofpolls.shellwave.core.db.entities.TerminalProfileEntity
import io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences
import io.github.lordofpolls.shellwave.core.prefs.BellMode
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.core.prefs.ReachabilityInterval
import io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences
import io.github.lordofpolls.shellwave.core.prefs.SessionLayoutPreferences
import io.github.lordofpolls.shellwave.core.prefs.ThemeMode
import io.github.lordofpolls.shellwave.core.prefs.WidgetPreferences
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.ssh.normalizeTmuxSessionName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Everything [buildConfigExport] wrote, with the exporting device's ids still on it. Nothing
 * reuses those ids: they exist so [ConfigImporter] can repoint each reference at the row's
 * freshly-assigned one. (T050: kotlinx.serialization rewrite of the org.json parser,
 * wire format unchanged.)
 */
data class ParsedConfig(
    val hosts: List<HostEntity>,
    val credentials: List<CredentialEntity>,
    val portForwards: List<PortForwardEntity>,
    val scripts: List<ScriptEntity>,
    val terminalProfiles: List<TerminalProfileEntity>,
    val colorSchemes: List<ColorSchemeEntity>,
    val keyBarLayouts: List<KeyBarLayoutEntity>,
    val settings: ImportedSettings,
)

data class ImportedSettings(
    val themeMode: ThemeMode? = null,
    val colourTheme: ColourTheme? = null,
    val exactSchemeColours: Boolean? = null,
    val bellMode: BellMode? = null,
    val fullWidthTerminal: Boolean? = null,
    val hideKeyBarWithKeyboard: Boolean? = null,
    val reachabilityEnabled: Boolean? = null,
    val reachabilityInterval: ReachabilityInterval? = null,
    val reachabilityAllowsMetered: Boolean? = null,
    val automationWasEnabled: Boolean? = null,
    val widgetPinnedScriptIds: List<Long> = emptyList(),
    val quickSettingsTileScriptId: Long? = null,
)

data class ConfigImportSummary(
    val hosts: Int = 0,
    val credentials: Int = 0,
    val portForwards: Int = 0,
    val scripts: Int = 0,
    val terminalProfiles: Int = 0,
    val colourSchemes: Int = 0,
    val keyBarLayouts: Int = 0,
    val notes: List<String> = emptyList(),
) {
    fun lines(): List<String> {
        val counts =
            listOfNotNull(
                counted(hosts, "host"),
                counted(credentials, "credential"),
                counted(portForwards, "tunnel"),
                counted(scripts, "script"),
                counted(terminalProfiles, "terminal profile"),
                counted(colourSchemes, "colour scheme"),
                counted(keyBarLayouts, "key bar layout"),
            )
        val headline =
            if (counts.isEmpty()) "That file held nothing to import."
            else "Imported ${counts.joinToString(", ")}."
        return listOf(headline) + notes
    }

    private fun counted(count: Int, noun: String): String? =
        when (count) {
            0 -> null
            1 -> "1 $noun"
            else -> "$count ${noun}s"
        }
}

fun parseConfigImport(text: String): ParsedConfig {
    val root =
        runCatching { Json.parseToJsonElement(text) as? JsonObject }
            .getOrNull() ?: throw IllegalArgumentException("That file is not JSON.")
    if (root.optString("format") != "shellwave-config") {
        throw IllegalArgumentException("That file is not a ShellSurge configuration export.")
    }
    val version = root.optInt("version") ?: 0
    if (version < 1) {
        throw IllegalArgumentException("That file is not a ShellSurge configuration export.")
    }
    if (version > CONFIG_EXPORT_VERSION) {
        throw IllegalArgumentException(
            "That export is in format version $version and this build reads up to " +
                "$CONFIG_EXPORT_VERSION. Update ShellSurge first.",
        )
    }
    return try {
        ParsedConfig(
            hosts = root.objects("hosts").map { it.toHost() },
            credentials = root.objects("credentials").map { it.toCredential() },
            portForwards = root.objects("portForwards").map { it.toPortForward() },
            scripts = root.objects("scripts").map { it.toScript() },
            terminalProfiles = root.objects("terminalProfiles").map { it.toTerminalProfile() },
            colorSchemes = root.objects("colourSchemes").map { it.toColorScheme() },
            keyBarLayouts = root.objects("keyBarLayouts").map { it.toKeyBarLayout() },
            settings = (root["settings"] as? JsonObject).toImportedSettings(),
        )
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("That export is missing something ShellSurge needs: ${e.message}")
    }
}

private fun JsonObject.toHost(): HostEntity =
    HostEntity(
        id = reqLong("id"),
        label = stringOrNull("label"),
        hostname = reqString("hostname"),
        port = reqInt("port"),
        username = reqString("username"),
        credentialId = reqLong("credentialId"),
        lastConnectedAt = longOrNull("lastConnectedAt"),
        createdAt = reqLong("createdAt"),
        resilientSession = optBoolean("resilientSession"),
        tmuxSessionName = normalizeTmuxSessionName(stringOrNull("tmuxSessionName")),
        terminalProfileId = longOrNull("terminalProfileId"),
        colorSchemeId = longOrNull("colorSchemeId"),
        keyBarLayoutId = longOrNull("keyBarLayoutId"),
        proxyJumpHostId = longOrNull("proxyJumpHostId"),
        macAddress = stringOrNull("macAddress"),
    )

private fun JsonObject.toCredential(): CredentialEntity =
    CredentialEntity(
        id = reqLong("id"),
        type = reqString("type"),
        label = stringOrNull("label"),
        keystoreAlias = null,
        secretIv = null,
        secretCiphertext = null,
        passphraseIv = null,
        passphraseCiphertext = null,
        publicKeyText = stringOrNull("publicKeyText"),
        createdAt = reqLong("createdAt"),
    )

private fun JsonObject.toPortForward(): PortForwardEntity =
    PortForwardEntity(
        id = reqLong("id"),
        hostId = reqLong("hostId"),
        type = reqString("type"),
        bindAddress = stringOrNull("bindAddress"),
        bindPort = reqInt("bindPort"),
        targetHost = stringOrNull("targetHost"),
        targetPort = intOrNull("targetPort"),
        autoStart = optBoolean("autoStart"),
    )

private fun JsonObject.toScript(): ScriptEntity =
    ScriptEntity(
        id = reqLong("id"),
        name = reqString("name"),
        icon = null,
        color = intOrNull("color"),
        targetHostId = longOrNull("targetHostId"),
        snippet = reqString("snippet"),
        mode = reqString("mode"),
        disconnectAfter = optBoolean("disconnectAfter"),
        paramsJson = reqString("paramsJson"),
        confirmBeforeRun = optBoolean("confirmBeforeRun"),
        allowAutomation = optBoolean("allowAutomation"),
        createdAt = reqLong("createdAt"),
    )

private fun JsonObject.toTerminalProfile(): TerminalProfileEntity =
    TerminalProfileEntity(
        id = reqLong("id"),
        name = reqString("name"),
        fontFamily = reqString("fontFamily"),
        customFontUri = stringOrNull("customFontUri"),
        fontSizeSp = reqDouble("fontSizeSp").toFloat(),
        lineHeightMultiplier = reqDouble("lineHeightMultiplier").toFloat(),
        cursorStyle = reqString("cursorStyle"),
        cursorBlink = optBoolean("cursorBlink"),
        scrollbackLines = reqInt("scrollbackLines"),
    )

private fun JsonObject.toColorScheme(): ColorSchemeEntity =
    ColorSchemeEntity(
        id = reqLong("id"),
        name = reqString("name"),
        isBuiltIn = optBoolean("isBuiltIn"),
        background = reqInt("background"),
        foreground = reqInt("foreground"),
        cursor = reqInt("cursor"),
        selection = reqInt("selection"),
        ansiColorsCsv = reqString("ansiColorsCsv"),
    )

private fun JsonObject.toKeyBarLayout(): KeyBarLayoutEntity =
    KeyBarLayoutEntity(
        id = reqLong("id"),
        name = reqString("name"),
        keysJson = reqString("keysJson"),
        rows = optInt("rows") ?: 1,
    )

private fun JsonObject?.toImportedSettings(): ImportedSettings {
    if (this == null) return ImportedSettings()
    val pinned = this["widgetPinnedScriptIds"] as? JsonArray
    return ImportedSettings(
        themeMode = enumOrNull(stringOrNull("themeMode")),
        // Old export files carry only the boolean; a stored enum name always wins.
        colourTheme = enumOrNull<ColourTheme>(stringOrNull("colourTheme"))
            ?: booleanOrNull("dynamicColour")?.let { if (it) ColourTheme.DYNAMIC else ColourTheme.SCHEMATIC },
        exactSchemeColours = booleanOrNull("exactSchemeColours"),
        bellMode = enumOrNull(stringOrNull("bellMode")),
        fullWidthTerminal = booleanOrNull("fullWidthTerminal"),
        hideKeyBarWithKeyboard = booleanOrNull("hideKeyBarWithKeyboard"),
        reachabilityEnabled = booleanOrNull("reachabilityEnabled"),
        reachabilityInterval = enumOrNull(stringOrNull("reachabilityInterval")),
        reachabilityAllowsMetered = booleanOrNull("reachabilityAllowsMetered"),
        automationWasEnabled = booleanOrNull("automationEnabled"),
        widgetPinnedScriptIds =
            pinned?.mapNotNull { (it as? JsonPrimitive)?.longOrNull } ?: emptyList(),
        quickSettingsTileScriptId = longOrNull("quickSettingsTileScriptId"),
    )
}

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.reqString(key: String): String =
    stringOrNull(key) ?: throw IllegalArgumentException("missing string field: $key")

private fun JsonObject.reqLong(key: String): Long =
    longOrNull(key) ?: throw IllegalArgumentException("missing long field: $key")

private fun JsonObject.reqInt(key: String): Int =
    intOrNull(key) ?: throw IllegalArgumentException("missing int field: $key")

private fun JsonObject.reqDouble(key: String): Double =
    (this[key] as? JsonPrimitive)?.doubleOrNull
        ?: throw IllegalArgumentException("missing number field: $key")

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull

private fun JsonObject.intOrNull(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.optInt(key: String): Int? = intOrNull(key)

private fun JsonObject.optString(key: String): String? = stringOrNull(key)

private fun JsonObject.optBoolean(key: String): Boolean =
    booleanOrNull(key) ?: false

private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
    name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() }

private data class InsertedRows(
    val summary: ConfigImportSummary,
    val scriptIds: Map<Long, Long>,
)

/**
 * Restores a parsed export into Room + prefs (T050). Platform side effects that need a
 * Context (widget refresh) stay with the app-side shell, `AndroidConfigImporter`.
 */
class ConfigImporter
constructor(
    private val db: ShellwaveDatabase,
    private val keyValueStore: KeyValueStore,
) {
    suspend fun importFromJson(text: String): ConfigImportSummary =
        restore(parseConfigImport(text))

    private suspend fun restore(parsed: ParsedConfig): ConfigImportSummary {
        val notes = mutableListOf<String>()
        // No explicit transaction here: Room's KMP JVM variant has no withTransaction
        // (Android-only); the Android shell wraps this call in one. Each DAO call is
        // individually transactional either way.
        val inserted = insertRows(parsed, notes)
        applySettings(parsed.settings, inserted.scriptIds, notes)
        return inserted.summary.copy(notes = notes)
    }

    private suspend fun insertRows(parsed: ParsedConfig, notes: MutableList<String>): InsertedRows {
        val profileIds = importTerminalProfiles(parsed.terminalProfiles, db.terminalProfileDao())
        val schemeIds = importColorSchemes(parsed.colorSchemes, db.colorSchemeDao())
        val layoutIds =
            parsed.keyBarLayouts.associate { it.id to db.keyBarLayoutDao().insert(it.copy(id = 0)) }
        val credentialIds =
            parsed.credentials.associate { it.id to db.credentialDao().insert(it.copy(id = 0)) }
        if (parsed.credentials.any { it.type != CredentialType.KEYBOARD_INTERACTIVE.name }) {
            notes +=
                "Passwords and keys were not in the file, so those credentials came across empty. " +
                    "Open each host and enter its secret again before connecting."
        }

        val hostIds = mutableMapOf<Long, Long>()
        parsed.hosts.forEach { host ->
            val credentialId = credentialIds[host.credentialId]
            if (credentialId == null) {
                notes += "${host.importName()}: skipped - it names a credential the file does not contain."
                return@forEach
            }
            hostIds[host.id] =
                db.hostDao().insert(
                    host.copy(
                        id = 0,
                        credentialId = credentialId,
                        terminalProfileId = host.terminalProfileId?.let { profileIds[it] },
                        colorSchemeId = host.colorSchemeId?.let { schemeIds[it] },
                        keyBarLayoutId = host.keyBarLayoutId?.let { layoutIds[it] },
                        // Repointed in the second pass below.
                        proxyJumpHostId = null,
                    ),
                )
        }

        parsed.hosts.forEach { host ->
            val newId = hostIds[host.id] ?: return@forEach
            val jumpTarget = host.proxyJumpHostId ?: return@forEach
            val jumpId = hostIds[jumpTarget]
            if (jumpId == null) {
                notes += "${host.importName()}: its proxy jump host was not imported, so it will connect directly."
                return@forEach
            }
            db.hostDao().getById(newId)?.let {
                db.hostDao().update(it.copy(proxyJumpHostId = jumpId))
            }
        }

        val forwards =
            parsed.portForwards.count { forward ->
                val hostId = hostIds[forward.hostId] ?: return@count false
                db.portForwardDao().insert(forward.copy(id = 0, hostId = hostId))
                true
            }

        val scriptIds =
            parsed.scripts.associate { script ->
                script.id to
                    db.scriptDao().insert(
                        script.copy(
                            id = 0,
                            targetHostId = script.targetHostId?.let { hostIds[it] },
                        ),
                    )
            }

        return InsertedRows(
            summary =
                ConfigImportSummary(
                    hosts = hostIds.size,
                    credentials = credentialIds.size,
                    portForwards = forwards,
                    scripts = scriptIds.size,
                    terminalProfiles = profileIds.size,
                    colourSchemes = schemeIds.size,
                    keyBarLayouts = layoutIds.size,
                ),
            scriptIds = scriptIds,
        )
    }

    private fun applySettings(
        settings: ImportedSettings,
        scriptIds: Map<Long, Long>,
        notes: MutableList<String>,
    ) {
        settings.themeMode?.let { AppearancePreferences.setThemeMode(keyValueStore, it) }
        settings.colourTheme?.let { AppearancePreferences.setColourTheme(keyValueStore, it) }
        settings.exactSchemeColours?.let { AppearancePreferences.setExactSchemeColours(keyValueStore, it) }
        settings.bellMode?.let { BellPreferences.set(keyValueStore, it) }
        settings.fullWidthTerminal?.let {
            SessionLayoutPreferences.setFullWidthTerminal(keyValueStore, it)
        }
        settings.hideKeyBarWithKeyboard?.let {
            SessionLayoutPreferences.setHideKeyBarWithKeyboard(keyValueStore, it)
        }
        settings.reachabilityEnabled?.let { ReachabilityPreferences.setEnabled(keyValueStore, it) }
        settings.reachabilityInterval?.let { ReachabilityPreferences.setInterval(keyValueStore, it) }
        settings.reachabilityAllowsMetered?.let {
            ReachabilityPreferences.setAllowsMetered(keyValueStore, it)
        }

        settings.widgetPinnedScriptIds
            .mapNotNull { scriptIds[it] }
            .forEach { WidgetPreferences.setPinned(keyValueStore, it, pinned = true) }
        settings.quickSettingsTileScriptId
            ?.let { scriptIds[it] }
            ?.let { WidgetPreferences.setQsTileScriptId(keyValueStore, it) }

        if (settings.automationWasEnabled == true) {
            notes +=
                "\"Let other apps run scripts\" was on when this was exported and has been left " +
                    "off - turn it on yourself, then copy the new token into whatever calls it."
        }
    }
}

private fun HostEntity.importName(): String = label ?: "$username@$hostname"

suspend fun importTerminalProfiles(
    profiles: List<TerminalProfileEntity>,
    dao: TerminalProfileDao,
): Map<Long, Long> =
    importOverDefault(
        profiles,
        idOf = { it.id },
        withId = { profile, id -> profile.copy(id = id) },
        getDefaultId = { dao.getDefault()?.id },
        update = dao::update,
        insert = dao::insert,
    )

suspend fun importColorSchemes(
    schemes: List<ColorSchemeEntity>,
    dao: ColorSchemeDao,
): Map<Long, Long> =
    importOverDefault(
        schemes,
        idOf = { it.id },
        withId = { scheme, id -> scheme.copy(id = id) },
        getDefaultId = { dao.getDefault()?.id },
        update = dao::update,
        insert = dao::insert,
    )

/**
 * "Default" is the lowest id, so the file's lowest-id row is written over this device's default
 * row, keeping its id so hosts pointing at it stay valid. Inserted as a new row it would sit above
 * the existing default where nothing reads it. The rest are per-host overrides and are added.
 */
private suspend fun <T> importOverDefault(
    rows: List<T>,
    idOf: (T) -> Long,
    withId: (T, Long) -> T,
    getDefaultId: suspend () -> Long?,
    update: suspend (T) -> Unit,
    insert: suspend (T) -> Long,
): Map<Long, Long> {
    val existingDefaultId = getDefaultId()
    return rows.sortedBy(idOf).mapIndexed { index, row ->
        idOf(row) to
            if (index == 0 && existingDefaultId != null) {
                update(withId(row, existingDefaultId))
                existingDefaultId
            } else {
                insert(withId(row, 0))
            }
    }.toMap()
}
