package io.github.lordofpolls.shellwave.feature.settings

import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.KeyBarLayoutEntity
import io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity
import io.github.lordofpolls.shellwave.core.db.entities.TerminalProfileEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The export format's own version, not the database's. */
const val CONFIG_EXPORT_VERSION = 1

private const val SECRETS_NOTE =
    "Passwords, private keys and passphrases are deliberately not in this file. They stay sealed " +
        "in this device's secure storage, and the sealed bytes could not be opened on another " +
        "device anyway."

/**
 * The user's configuration as one JSON document (T050: kotlinx.serialization rewrite of the
 * original org.json builder, wire format unchanged).
 *
 * An allowlist of named fields, never a dump of every table and column: `credentials` rows
 * carry the sealed password, private key and passphrase, so a column added later stays out of
 * the export until someone decides it belongs. `script_runs` is left out entirely — a captured
 * run holds whatever the command printed.
 */
fun buildConfigExport(
    hosts: List<HostEntity>,
    credentials: List<CredentialEntity>,
    portForwards: List<PortForwardEntity>,
    scripts: List<ScriptEntity>,
    terminalProfiles: List<TerminalProfileEntity>,
    colorSchemes: List<ColorSchemeEntity>,
    keyBarLayouts: List<KeyBarLayoutEntity>,
    settings: Map<String, Any?>,
    exportedAt: String,
): String {
    val root = buildJsonObject {
        put("format", JsonPrimitive("shellwave-config"))
        put("version", JsonPrimitive(CONFIG_EXPORT_VERSION))
        put("exportedAt", JsonPrimitive(exportedAt))
        put("note", JsonPrimitive(SECRETS_NOTE))
        put("settings", jsonOf(*settings.toList().toTypedArray()))
        put("hosts", JsonArray(hosts.map { host ->
            jsonOf(
                "id" to host.id,
                "label" to host.label,
                "hostname" to host.hostname,
                "port" to host.port,
                "username" to host.username,
                "credentialId" to host.credentialId,
                "resilientSession" to host.resilientSession,
                "tmuxSessionName" to host.tmuxSessionName,
                "terminalProfileId" to host.terminalProfileId,
                "colorSchemeId" to host.colorSchemeId,
                "keyBarLayoutId" to host.keyBarLayoutId,
                "proxyJumpHostId" to host.proxyJumpHostId,
                // agentForwarding and its key ids are left out: ids don't survive a device
                // move, and an imported host should start with forwarding off.
                "macAddress" to host.macAddress,
                "createdAt" to host.createdAt,
                "lastConnectedAt" to host.lastConnectedAt,
            )
        }))
        // Identity only. The sealed columns and their IVs must never be listed here.
        put("credentials", JsonArray(credentials.map { credential ->
            jsonOf(
                "id" to credential.id,
                "type" to credential.type,
                "label" to credential.label,
                "publicKeyText" to credential.publicKeyText,
                "createdAt" to credential.createdAt,
            )
        }))
        put("portForwards", JsonArray(portForwards.map { forward ->
            jsonOf(
                "id" to forward.id,
                "hostId" to forward.hostId,
                "type" to forward.type,
                "bindAddress" to forward.bindAddress,
                "bindPort" to forward.bindPort,
                "targetHost" to forward.targetHost,
                "targetPort" to forward.targetPort,
                "autoStart" to forward.autoStart,
            )
        }))
        put("scripts", JsonArray(scripts.map { script ->
            jsonOf(
                "id" to script.id,
                "name" to script.name,
                "color" to script.color,
                "targetHostId" to script.targetHostId,
                "snippet" to script.snippet,
                "mode" to script.mode,
                "disconnectAfter" to script.disconnectAfter,
                "paramsJson" to script.paramsJson,
                "confirmBeforeRun" to script.confirmBeforeRun,
                "allowAutomation" to script.allowAutomation,
                "createdAt" to script.createdAt,
            )
        }))
        put("terminalProfiles", JsonArray(terminalProfiles.map { profile ->
            jsonOf(
                "id" to profile.id,
                "name" to profile.name,
                "fontFamily" to profile.fontFamily,
                "customFontUri" to profile.customFontUri,
                "fontSizeSp" to profile.fontSizeSp,
                "lineHeightMultiplier" to profile.lineHeightMultiplier,
                "cursorStyle" to profile.cursorStyle,
                "cursorBlink" to profile.cursorBlink,
                "scrollbackLines" to profile.scrollbackLines,
            )
        }))
        put("colourSchemes", JsonArray(colorSchemes.map { scheme ->
            jsonOf(
                "id" to scheme.id,
                "name" to scheme.name,
                "isBuiltIn" to scheme.isBuiltIn,
                "background" to scheme.background,
                "foreground" to scheme.foreground,
                "cursor" to scheme.cursor,
                "selection" to scheme.selection,
                "ansiColorsCsv" to scheme.ansiColorsCsv,
            )
        }))
        put("keyBarLayouts", JsonArray(keyBarLayouts.map { layout ->
            jsonOf(
                "id" to layout.id,
                "name" to layout.name,
                "keysJson" to layout.keysJson,
                "rows" to layout.rows,
            )
        }))
    }
    return Json { prettyPrint = true }.encodeToString(root)
}

/** `JsonNull` and not a dropped key: explicit nulls keep the field list self-documenting. */
private fun jsonOf(vararg pairs: Pair<String, Any?>) = buildJsonObject {
    pairs.forEach { (key, value) ->
        put(key, value.toJsonElement())
    }
}

private fun Any?.toJsonElement(): JsonElement =
    when (this) {
        null -> JsonNull
        is String -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        is Int -> JsonPrimitive(this)
        is Long -> JsonPrimitive(this)
        is Float -> JsonPrimitive(this.toDouble())
        is Double -> JsonPrimitive(this)
        is Collection<*> -> JsonArray(map { it.toJsonElement() })
        else -> JsonPrimitive(toString())
    }
