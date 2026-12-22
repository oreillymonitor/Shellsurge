@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptRunEntity
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.desktop.theme.DesktopSpacing
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformFileTransfer
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.PortForwardManager
import io.github.lordofpolls.shellwave.ssh.RemoteEntry
import io.github.lordofpolls.shellwave.ssh.ScriptRunner
import io.github.lordofpolls.shellwave.ssh.TunnelState
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.EmptyState
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.StatusSquareSize
import io.github.lordofpolls.shellwave.ui.design.neutral
import io.github.lordofpolls.shellwave.ui.design.ok
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Embedded-tailnet panel for the Settings pane. All state bindings, the sealed-key hand-off to
 * `backend.start`, the ping flow and the forward add/stop flow are unchanged from the original
 * sidebar panel; only the presentation moved onto the shared widgets.
 */
@Composable
internal fun TailscalePanel(
    backend: TailscaleBackend,
    linkOpener: PlatformLinkOpener,
    prefs: KeyValueStore,
) {
    val status by backend.status.collectAsState()
    val peers by backend.peers.collectAsState()
    val forwards by backend.forwards.collectAsState()
    val scope = rememberCoroutineScope()

    // Android key parity: TailscalePreferences owns these keys (tailscale_hostname / _control_url),
    // so a config bundle round-trips between the two platforms unchanged.
    var hostname by remember { mutableStateOf(TailscalePreferences.getHostname(prefs)) }
    var controlUrl by remember { mutableStateOf(TailscalePreferences.getControlUrl(prefs)) }
    var autoStart by remember { mutableStateOf(TailscalePreferences.isAutoStartEnabled(prefs)) }
    var authKey by remember { mutableStateOf("") }
    var featureEnabled by remember { mutableStateOf(TailscalePreferences.isEnabled(prefs)) }
    var startError by remember { mutableStateOf<String?>(null) }
    var pingSummary by remember { mutableStateOf<String?>(null) }
    var forwardHost by remember { mutableStateOf("") }
    var forwardPort by remember { mutableStateOf("22") }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        SectionLabel("Tailnet (embedded)")
        // Status line: state word in the status vocabulary, identity in the mono face.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val stateColor = when {
                status.isRunning -> StatusColors.ok()
                status.needsLogin -> StatusColors.neutral()
                else -> StatusColors.neutral()
            }
            Box(Modifier.size(StatusSquareSize).background(stateColor))
            MachineText(status.state, style = MaterialTheme.typography.labelLarge, color = stateColor)
            buildString {
                status.selfHostname?.let { append(" · $it") }
                status.selfIp?.let { append(" · $it") }
                if (status.proxyPort > 0) append(" · proxy :${status.proxyPort}")
            }.takeIf { it.isNotEmpty() }?.let {
                MachineText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        status.lastError?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (status.needsLogin && !status.authUrl.isNullOrBlank()) {
            ActionTrayChip("Open sign-in page", {
                val url = status.authUrl!!
                scope.launch { linkOpener.openExternalUrl(url) }
            }, icon = Icons.AutoMirrored.Outlined.OpenInNew)
        }
        DesktopTextField(
            value = hostname,
            onValueChange = { hostname = it },
            label = "Node hostname",
        )
        DesktopTextField(
            value = controlUrl,
            onValueChange = { controlUrl = it },
            label = "Control URL (blank = Tailscale)",
        )
        DesktopTextField(
            value = authKey,
            onValueChange = { authKey = it },
            label = "Auth key (optional, sealed on Start)",
            password = true,
        )
        CheckboxRow("Enable embedded Tailscale", featureEnabled) { enabled ->
            featureEnabled = enabled
            TailscalePreferences.setEnabled(prefs, enabled)
        }
        if (!featureEnabled) {
            MachineText(
                "Off: sessions dial hosts directly, and the app won't bring the node up.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CheckboxRow("Start tailnet when the app launches", autoStart) { enabled ->
            autoStart = enabled
            TailscalePreferences.setAutoStartEnabled(prefs, enabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
            Button(
                enabled = featureEnabled && !status.isActive,
                onClick = {
                    TailscalePreferences.setHostname(prefs, hostname)
                    TailscalePreferences.setControlUrl(prefs, controlUrl)
                    val key = authKey.trim().ifBlank { null }
                    startError = null
                    scope.launch {
                        backend.start(
                            TailscaleConfig(
                                enabled = true,
                                hostname = hostname.trim(),
                                controlUrl = controlUrl.trim(),
                                authKeyPresent = key != null ||
                                    prefs.getBoolean("tailscale.authKeyPresent", false),
                            ),
                            authKey = key,
                        ).onSuccess {
                            if (key != null) prefs.putBoolean("tailscale.authKeyPresent", true)
                            authKey = ""
                        }.onFailure { failure ->
                            // A real spawn/IPC/auth failure, not a swallowed Result.
                            startError = failure.message ?: failure.javaClass.simpleName
                        }
                    }
                },
            ) { Text("Start") }
            startError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            ActionTrayChip("Stop", { scope.launch { backend.stop() } }, enabled = status.isActive, icon = Icons.Outlined.Stop)
            ActionTrayChip(
                "Logout",
                {
                    scope.launch {
                        backend.logout()
                        // The sealed key is gone with the profile; clear the flag so the
                        // panel stops treating the next start as key-backed (audit M1).
                        prefs.putBoolean("tailscale.authKeyPresent", false)
                    }
                },
                enabled = status.isActive,
                icon = Icons.AutoMirrored.Outlined.Logout,
            )
        }

        if (peers.isNotEmpty()) {
            SectionLabel("Peers (click to ping)")
            peers.forEach { peer -> PeerRow(peer, onClick = { pingPeer(backend, peer, scope) { pingSummary = it } }) }
        }
        pingSummary?.let {
            MachineText(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        }

        SectionLabel("Port forwards")
        forwards.forEach { forward ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MachineText(
                    "127.0.0.1:${forward.localPort} → ${forward.targetHost}:${forward.targetPort}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ActionTrayChip(
                    "Stop",
                    { scope.launch { backend.stopTcpForward(forward.localPort) } },
                    icon = Icons.Outlined.Stop,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
            DesktopTextField(
                value = forwardHost,
                onValueChange = { forwardHost = it },
                label = "Target host",
                modifier = Modifier.weight(1f),
            )
            DesktopTextField(
                value = forwardPort,
                onValueChange = { forwardPort = it.filter { c -> c.isDigit() } },
                label = "Port",
                modifier = Modifier.width(110.dp),
            )
            ActionTrayChip(
                "Add",
                {
                    scope.launch { backend.startTcpForward(forwardHost.trim(), forwardPort.toInt()) }
                },
                enabled = status.isRunning && forwardHost.isNotBlank() && forwardPort.toIntOrNull() != null,
                icon = Icons.Outlined.Add,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

/** One peer row: online square, host name, tailnet address, advertised subnet routes. */
@Composable
private fun PeerRow(peer: BackendTailscalePeer, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DesktopRadii.chip))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .size(StatusSquareSize)
                    .background(if (peer.online) StatusColors.ok() else StatusColors.neutral())
            )
            Text(peer.hostName, style = MaterialTheme.typography.bodyMedium)
            MachineText(
                peer.primaryAddress,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (peer.primaryRoutes.isNotEmpty()) {
            MachineText(
                "routes: ${peer.primaryRoutes.joinToString(" · ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The ping flow, verbatim from the old inline peer click handler. */
private fun pingPeer(
    backend: TailscaleBackend,
    peer: BackendTailscalePeer,
    scope: CoroutineScope,
    setSummary: (String) -> Unit,
) {
    setSummary("Pinging ${peer.primaryAddress}…")
    scope.launch {
        val r = backend.pingPeer(peer.primaryAddress)
        setSummary(
            if (r.isSuccess) {
                "${r.nodeName.ifBlank { peer.hostName }}: ${r.latencyMs} ms" +
                    " (${if (r.direct) "direct" else "relay ${r.derpRegionCode}"})" +
                    " via ${r.endpoint.ifBlank { r.ip }}"
            } else {
                "Ping to ${peer.hostName} failed: ${r.error}"
            }
        )
    }
}

/**
 * AI provider settings (T053): provider/endpoint/model + sealed API key, separate opt-in
 * toggles for prompt refinement and automatic digests, HTTPS enforcement shared with
 * `AiProviderConfig.validationError`, and an off-device privacy banner whenever a remote
 * endpoint is enabled. Only non-secret fields reach prefs; the key is sealed via
 * `AiApiKeyStore` on save. Handlers are unchanged; the provider radios became chips.
 *
 * NOTE (AUDIT_REPORT.md §2.3): nothing consumes the saved configuration yet — the
 * `OpenAiCompatibleTextBackend` is never constructed. Visual refactor only; wiring it is
 * backend work and stays out of scope.
 */
@Composable
internal fun AiSettingsPanel(
    prefs: KeyValueStore,
    onSaveApiKey: suspend (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var providerType by remember {
        mutableStateOf(
            runCatching {
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.valueOf(
                    prefs.getString("ai.providerType", "DISABLED") ?: "DISABLED"
                )
            }.getOrDefault(io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED)
        )
    }
    var baseUrl by remember { mutableStateOf(prefs.getString("ai.baseUrl", "") ?: "") }
    var modelId by remember { mutableStateOf(prefs.getString("ai.modelId", "") ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var refinement by remember { mutableStateOf(prefs.getBoolean("ai.promptRefinementEnabled", false)) }
    var autoDigest by remember { mutableStateOf(prefs.getBoolean("ai.autoSessionDigestEnabled", false)) }
    var digestConfirmed by remember { mutableStateOf(prefs.getBoolean("ai.remoteDigestConfirmed", false)) }
    var saveNote by remember { mutableStateOf<String?>(null) }

    val config = io.github.lordofpolls.shellwave.core.ai.AiProviderConfig(
        providerType = providerType,
        baseUrl = baseUrl.trim(),
        modelId = modelId.trim(),
        promptRefinementEnabled = refinement,
        autoSessionDigestEnabled = autoDigest,
        remoteDigestConfirmed = digestConfirmed,
    )
    val validationError = config.validationError()
    val isRemote = providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED &&
        !config.isLoopbackBaseUrl

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        SectionLabel("AI assistance (opt-in)")
        Row(horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
            listOf(
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED to "Disabled",
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER to "OpenRouter",
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.CUSTOM_OPENAI_COMPATIBLE to "Custom / local",
            ).forEach { (value, label) ->
                FilterChip(
                    selected = providerType == value,
                    onClick = { providerType = value },
                    label = { Text(label) },
                )
            }
        }
        if (providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED) {
            DesktopTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = "Base URL",
                placeholder = "https://openrouter.ai/api/v1",
                isError = validationError != null && !baseUrl.isBlank(),
            )
            DesktopTextField(
                value = modelId,
                onValueChange = { modelId = it },
                label = "Model ID",
            )
            DesktopTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = "API key",
                password = true,
                supportingText = "Blank keeps the sealed key. Sealed into the vault on save.",
            )
            CheckboxRow("Prompt refinement", refinement, { refinement = it })
            CheckboxRow("Automatic session digests", autoDigest, { autoDigest = it })
            if (isRemote && autoDigest) {
                CheckboxRow("I understand digests leave this device", digestConfirmed, { digestConfirmed = it })
            }
            if (isRemote && (refinement || autoDigest)) {
                Text(
                    "Privacy: prompt/digest text is sent to ${config.baseUrl} and leaves this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            validationError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                enabled = validationError == null,
                onClick = {
                    prefs.putString("ai.providerType", providerType.name)
                    prefs.putString("ai.baseUrl", baseUrl.trim())
                    prefs.putString("ai.modelId", modelId.trim())
                    prefs.putBoolean("ai.promptRefinementEnabled", refinement)
                    prefs.putBoolean("ai.autoSessionDigestEnabled", autoDigest)
                    prefs.putBoolean("ai.remoteDigestConfirmed", digestConfirmed)
                    val keyToSave = apiKey.trim()
                    scope.launch {
                        if (keyToSave.isNotEmpty()) {
                            onSaveApiKey(keyToSave)
                            apiKey = ""
                            saveNote = "Saved (key sealed in vault)."
                        } else {
                            saveNote = "Saved."
                        }
                    }
                },
            ) { Text("Save AI settings") }
            saveNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Param definition decoded from `ScriptEntity.paramsJson` (same wire format as Android's). */
private data class DesktopScriptParam(
    val name: String,
    val type: String = "TEXT",
    val label: String = name,
    val choices: List<String> = emptyList(),
)

private fun decodeDesktopScriptParams(json: String): List<DesktopScriptParam> {
    if (json.isBlank()) return emptyList()
    val root = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(json)
    }.getOrNull() ?: return emptyList()
    val arr = root as? kotlinx.serialization.json.JsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
        val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        fun str(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullCompat()
        val name = str("name") ?: return@mapNotNull null
        val choices = (obj["choices"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullCompat() }
            ?: emptyList()
        DesktopScriptParam(
            name = name,
            type = str("type") ?: "TEXT",
            label = str("label") ?: name,
            choices = choices,
        )
    }
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullCompat(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

private fun redactSecrets(text: String, secrets: List<String>): String =
    secrets.fold(text) { acc, s -> if (s.isEmpty()) acc else acc.replace(s, "[REDACTED]") }

/**
 * Saved-scripts dialog for one host (T044): run CAPTURE-mode scripts through the shared
 * `ScriptRunner`, substitute `{{params}}` (SECRET values redacted from persisted output),
 * record `ScriptRunEntity` history, and create simple new scripts. Full editor parity remains
 * with the shared feature screens. The run/execute/create handlers are unchanged.
 */
@Composable
internal fun ScriptsDialog(
    host: HostEntity,
    scriptRunner: ScriptRunner,
    resolveAuth: suspend (HostEntity) -> AuthMethod?,
    onInsertRun: suspend (ScriptRunEntity) -> Unit,
    onCreateScript: suspend (ScriptEntity) -> Unit,
    onDismiss: () -> Unit,
    scripts: List<ScriptEntity>,
) {
    val scope = rememberCoroutineScope()
    var runningScript by remember { mutableStateOf<ScriptEntity?>(null) }
    var paramValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newSnippet by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scripts for ${host.label ?: host.hostname}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            ) {
                if (scripts.isEmpty()) {
                    EmptyState("No saved scripts target this host yet.")
                }
                scripts.forEach { script ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(script.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        ActionTrayChip("Run", {
                            runningScript = script
                            confirmed = !script.confirmBeforeRun
                            resultText = null
                            paramValues = decodeDesktopScriptParams(script.paramsJson)
                                .associate { it.name to "" }
                        }, icon = Icons.Outlined.PlayArrow)
                    }
                }

                runningScript?.let { script ->
                    val defs = decodeDesktopScriptParams(script.paramsJson)
                    SettingsGroup(title = "Run “${script.name}”") {
                        defs.forEach { def ->
                            DesktopTextField(
                                value = paramValues[def.name] ?: "",
                                onValueChange = { paramValues = paramValues + (def.name to it) },
                                label = def.label,
                                password = def.type == "SECRET",
                            )
                        }
                        if (script.confirmBeforeRun && !confirmed) {
                            ActionTrayChip("Confirm run", { confirmed = true })
                        }
                        Button(
                            enabled = confirmed,
                            onClick = {
                                val values = paramValues
                                scope.launch {
                                    resultText = "Running…"
                                    val auth = resolveAuth(host)
                                    if (auth == null) {
                                        resultText = "No usable credential for this host (unlock the vault or connect once interactively)."
                                        return@launch
                                    }
                                    val command = io.github.lordofpolls.shellwave.core.util
                                        .substituteParams(script.snippet, values)
                                    val startedAt = System.currentTimeMillis()
                                    val result = scriptRunner.runCapture(
                                        "Script: ${script.name}",
                                        host.hostname, host.port, host.username, auth, command,
                                    )
                                    val secrets = defs.filter { it.type == "SECRET" }
                                        .mapNotNull { values[it.name] }.filter { it.isNotEmpty() }
                                    fun marked(text: String, truncated: Boolean) =
                                        redactSecrets(if (truncated) text + "[truncated]" else text, secrets)
                                    val entity = ScriptRunEntity(
                                        scriptId = script.id,
                                        startedAt = startedAt,
                                        finishedAt = System.currentTimeMillis(),
                                        exitStatus = result.exitStatus,
                                        stdout = marked(result.stdout, result.stdoutTruncated),
                                        stderr = marked(result.stderr, result.stderrTruncated),
                                    )
                                    onInsertRun(entity)
                                    resultText = buildString {
                                        if (result.error != null) {
                                            append("Error: ${result.error}\n")
                                        } else {
                                            append("Exit: ${result.exitStatus}\n")
                                        }
                                        if (!entity.stdout.isNullOrBlank()) append(entity.stdout)
                                        if (!entity.stderr.isNullOrBlank()) append("\n[stderr] ${entity.stderr}")
                                    }
                                }
                            },
                        ) { Text("Execute") }
                    }
                }
                resultText?.let { output ->
                    SettingsGroup {
                        // Script output is machine truth: mono face, capped height inside the
                        // already-scrolling dialog column.
                        MachineText(
                            output,
                            style = MaterialTheme.typography.bodySmall,
                            softWrap = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }

                SettingsGroup(title = "New script") {
                    DesktopTextField(newName, { newName = it }, label = "Name")
                    DesktopTextField(
                        newSnippet, { newSnippet = it },
                        label = "Snippet",
                        placeholder = "{{param}} supported",
                        singleLine = false,
                    )
                    ActionTrayChip(
                        "Save script",
                        {
                            scope.launch {
                                onCreateScript(
                                    ScriptEntity(
                                        name = newName.trim(),
                                        icon = null,
                                        color = null,
                                        targetHostId = host.id,
                                        snippet = newSnippet,
                                        mode = "CAPTURE",
                                        disconnectAfter = false,
                                        paramsJson = "[]",
                                        confirmBeforeRun = false,
                                        createdAt = System.currentTimeMillis(),
                                    )
                                )
                                newName = ""
                                newSnippet = ""
                            }
                        },
                        enabled = newName.isNotBlank() && newSnippet.isNotBlank(),
                        icon = Icons.Outlined.Add,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/**
 * Port-forwards dialog for one host (T044): list stored forwards with live tunnel state
 * for the host's open tab, start/stop toggles through the tab's shared
 * `PortForwardManager`, and a create form (LOCAL/REMOTE/DYNAMIC). The start/stop/create
 * handlers are unchanged; the type radios became chips.
 */
@Composable
internal fun TunnelsDialog(
    host: HostEntity,
    forwardManager: PortForwardManager?,
    scope: CoroutineScope,
    loadForwards: suspend () -> List<io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity>,
    onCreateForward: suspend (io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var forwards by remember(host.id) {
        mutableStateOf<List<io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity>>(emptyList())
    }
    var type by remember { mutableStateOf("LOCAL") }
    var bindPort by remember { mutableStateOf("8080") }
    var targetHost by remember { mutableStateOf("") }
    var targetPort by remember { mutableStateOf("22") }
    var autoStart by remember { mutableStateOf(false) }

    LaunchedEffect(host.id) {
        forwards = loadForwards()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tunnels for ${host.label ?: host.hostname}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            ) {
                if (forwardManager == null) {
                    Text(
                        "Connect to this host first to start or stop tunnels live.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (forwards.isEmpty()) {
                    EmptyState("No port forwards saved for this host yet.")
                }
                forwards.forEach { forward ->
                    val tunnel = forwardManager?.tunnels?.get(forward.id)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MachineText(forward.type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                MachineText(
                                    "${forward.bindAddress ?: "127.0.0.1"}:${forward.bindPort}" +
                                        if (forward.type == "DYNAMIC") " (SOCKS5)" else
                                            " → ${forward.targetHost}:${forward.targetPort}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            TunnelStatusMarker(tunnel?.state, tunnel?.error)
                        }
                        if (forwardManager != null) {
                            val running = tunnel?.state == TunnelState.RUNNING
                            ActionTrayChip(
                                if (running) "Stop" else "Start",
                                {
                                    scope.launch {
                                        if (running) forwardManager.stop(forward.id)
                                        else forwardManager.start(forward)
                                    }
                                },
                                icon = if (running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            )
                        }
                    }
                }

                SettingsGroup(title = "New forward") {
                    Row(horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
                        listOf("LOCAL", "REMOTE", "DYNAMIC").forEach { candidate ->
                            FilterChip(
                                selected = type == candidate,
                                onClick = { type = candidate },
                                label = { Text(candidate) },
                            )
                        }
                    }
                    DesktopTextField(
                        bindPort, { bindPort = it.filter { c -> c.isDigit() } },
                        label = "Bind port",
                    )
                    if (type != "DYNAMIC") {
                        DesktopTextField(targetHost, { targetHost = it }, label = "Target host")
                        DesktopTextField(
                            targetPort, { targetPort = it.filter { c -> c.isDigit() } },
                            label = "Target port",
                        )
                    }
                    CheckboxRow("Start automatically on connect", autoStart, { autoStart = it })
                    ActionTrayChip(
                        "Save forward",
                        {
                            scope.launch {
                                onCreateForward(
                                    io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity(
                                        hostId = host.id,
                                        type = type,
                                        bindAddress = "127.0.0.1",
                                        bindPort = bindPort.toInt(),
                                        targetHost = targetHost.trim().ifBlank { null },
                                        targetPort = targetPort.toIntOrNull(),
                                        autoStart = autoStart,
                                    )
                                )
                                forwards = loadForwards()
                            }
                        },
                        enabled = bindPort.toIntOrNull() != null &&
                            (type == "DYNAMIC" || (targetHost.isNotBlank() && targetPort.toIntOrNull() != null)),
                        icon = Icons.Outlined.Add,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/**
 * SFTP file browser for the selected session (T043 remainder): remote listing with
 * navigation, download of the selected file, and upload of picked local files — all
 * through the shared session SFTP surface and `PlatformFileTransfer`. The
 * list/upload/download handlers are unchanged; the emoji glyphs became icons and the
 * entry list became a lazy, virtualised column.
 */
@Composable
internal fun SftpBrowserDialog(
    session: DesktopSshSession,
    fileTransfer: PlatformFileTransfer,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var path by remember(session) { mutableStateOf(".") }
    var entries by remember(session) {
        mutableStateOf<List<RemoteEntry>>(emptyList())
    }
    var status by remember(session) { mutableStateOf<String?>(null) }
    var selectedPath by remember(session) { mutableStateOf<String?>(null) }

    LaunchedEffect(path) {
        status = "Loading $path…"
        session.listRemoteDirectory(path).fold(
            onSuccess = { listing ->
                path = listing.path
                entries = listing.entries.sortedWith(
                    compareByDescending<RemoteEntry> { it.isDirectory }
                        .thenBy { it.name.lowercase() },
                )
                status = null
            },
            onFailure = { status = "List failed: ${it.message}" },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Files — ${session.label}") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
                DesktopTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = "Remote path",
                    placeholder = "/home/you",
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconAction(
                        Icons.Outlined.ArrowUpward,
                        "Go to parent folder",
                        {
                            val parent = path.substringBeforeLast('/', "")
                            path = parent.ifBlank { if (path.startsWith('/')) "/" else "." }
                        },
                        enabled = path != "/" && path != ".",
                    )
                    IconAction(
                        Icons.Outlined.UploadFile,
                        "Upload files…",
                        {
                            scope.launch {
                                val picked = fileTransfer.pickFilesToUpload()
                                picked.forEach { ref ->
                                    status = "Uploading ${ref.displayName}…"
                                    val remote = joinRemote(path, ref.displayName)
                                    session.uploadFile(remote, ref) { done, total ->
                                        status = "Uploading ${ref.displayName}: $done/$total"
                                    }.fold(
                                        onSuccess = { status = "Uploaded ${ref.displayName}" },
                                        onFailure = { status = "Upload ${ref.displayName} failed: ${it.message}" },
                                    )
                                }
                                // Refresh listing after uploads.
                                path = path
                            }
                        },
                    )
                    IconAction(
                        Icons.Outlined.Download,
                        "Download selected file",
                        {
                            val file = selectedPath ?: return@IconAction
                            val name = file.substringAfterLast('/')
                            scope.launch {
                                val target = fileTransfer.pickDownloadTarget(name)
                                if (target == null) {
                                    status = "Download cancelled."
                                    return@launch
                                }
                                status = "Downloading $name…"
                                session.downloadFile(file, target) { done, total ->
                                    status = "Downloading $name: $done/$total"
                                }.fold(
                                    onSuccess = { status = "Downloaded $name" },
                                    onFailure = { status = "Download $name failed: ${it.message}" },
                                )
                            }
                        },
                        enabled = selectedPath != null,
                    )
                    Spacer(Modifier.weight(1f))
                    MachineText(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                status?.let {
                    MachineText(it, style = MaterialTheme.typography.bodySmall)
                }
                if (entries.isEmpty()) {
                    EmptyState("Empty directory.")
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(entries, key = { it.path }) { entry ->
                            val selected = selectedPath == entry.path
                            Surface(
                                shape = RoundedCornerShape(DesktopRadii.chip),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else androidx.compose.ui.graphics.Color.Transparent,
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPath = entry.path
                                            if (entry.isDirectory) path = entry.path
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                                ) {
                                    Icon(
                                        if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                        contentDescription = if (entry.isDirectory) "Directory" else "File",
                                        tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!entry.isDirectory && entry.size >= 0) {
                                        MachineText(
                                            formatBytes(entry.size),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

private fun joinRemote(dir: String, name: String): String =
    if (dir.endsWith('/')) dir + name else "$dir/$name"

private fun formatBytes(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KiB"
    size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MiB"
    else -> "${size / (1024 * 1024 * 1024)} GiB"
}
