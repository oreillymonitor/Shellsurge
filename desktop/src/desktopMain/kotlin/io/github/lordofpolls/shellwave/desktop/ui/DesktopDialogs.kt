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
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import io.github.lordofpolls.shellwave.ui.design.warn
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
    onBrowsePeers: (() -> Unit)? = null,
    showHeader: Boolean = true,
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
        if (showHeader) {
            SectionLabel("Tailnet (embedded)")
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Status line: state word in the status vocabulary, identity in the mono face.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val stateColor = when {
                        status.isRunning -> StatusColors.ok()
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
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
        ) {
            if (onBrowsePeers != null) {
                ActionTrayChip(
                    "Browse tailnet devices",
                    onBrowsePeers,
                    icon = Icons.Outlined.Hub,
                )
            }
            if (status.needsLogin && !status.authUrl.isNullOrBlank()) {
                ActionTrayChip("Open sign-in page", {
                    val url = status.authUrl!!
                    scope.launch { linkOpener.openExternalUrl(url) }
                }, icon = Icons.AutoMirrored.Outlined.OpenInNew)
            }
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
        DesktopSettingsSwitch(
            title = "Enable embedded Tailscale",
            description = if (!featureEnabled) "Off: sessions dial hosts directly." else null,
            checked = featureEnabled,
            onCheckedChange = { enabled ->
                featureEnabled = enabled
                TailscalePreferences.setEnabled(prefs, enabled)
            },
        )
        DesktopSettingsSwitch(
            title = "Auto-start on launch",
            checked = autoStart,
            onCheckedChange = { enabled ->
                autoStart = enabled
                TailscalePreferences.setAutoStartEnabled(prefs, enabled)
            },
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
        ) {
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
        startError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        if (peers.isNotEmpty()) {
            DesktopSettingsDivider()
            SectionLabel("Peers (click to ping)")
            peers.forEach { peer -> PeerRow(peer, onClick = { pingPeer(backend, peer, scope) { pingSummary = it } }) }
        }
        pingSummary?.let {
            MachineText(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        }

        DesktopSettingsDivider()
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
 * Thrown by desktop secret-saving callbacks when the vault is locked or uninitialized and the
 * shell has queued the save behind the create/unlock dialog. Callers should show a calm
 * informational note instead of treating this as a failure.
 */
internal class VaultActionDeferredException(val itemLabel: String) :
    Exception("Create or unlock the vault to finish saving $itemLabel.")

/**
 * AI provider settings (T053): guided OpenRouter onboarding (1-click OAuth PKCE sign-in, curated
 * model presets with free auto-router default, live connection tester, and saved-key management),
 * local Ollama/LM Studio presets, HTTPS enforcement shared with `AiProviderConfig.validationError`,
 * and an off-device privacy banner whenever a remote endpoint is enabled. Only non-secret fields
 * reach prefs; the key is sealed via `AiApiKeyStore` and consumed by `OpenAiCompatibleTextBackend`.
 */
@Composable
internal fun AiSettingsPanel(
    prefs: KeyValueStore,
    onSaveApiKey: suspend (String) -> Unit,
    showHeader: Boolean = true,
    hasStoredApiKey: Boolean = false,
    onClearApiKey: (() -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    onConnectOpenRouter: (suspend () -> Result<String>)? = null,
    onTestConnection: (suspend (io.github.lordofpolls.shellwave.core.ai.AiProviderConfig, String?) -> io.github.lordofpolls.shellwave.core.ai.AiTestResult)? = null,
    vaultLocked: Boolean = false,
    onUnlockVault: (() -> Unit)? = null,
    onChanged: (() -> Unit)? = null,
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
    var keyStored by remember(hasStoredApiKey) { mutableStateOf(hasStoredApiKey) }
    var refinement by remember { mutableStateOf(prefs.getBoolean("ai.promptRefinementEnabled", false)) }
    var saveNote by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf(false) }
    var oauthJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<io.github.lordofpolls.shellwave.core.ai.AiTestResult?>(null) }

    DisposableEffect(Unit) {
        onDispose { oauthJob?.cancel() }
    }

    val config = io.github.lordofpolls.shellwave.core.ai.AiProviderConfig(
        providerType = providerType,
        baseUrl = baseUrl.trim(),
        modelId = modelId.trim(),
        promptRefinementEnabled = refinement,
        autoSessionDigestEnabled = false,
        remoteDigestConfirmed = false,
    )
    val validationError = config.validationError()
    val isRemote = providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED &&
        !config.isLoopbackBaseUrl
    val isOpenRouter = providerType == io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER
    val isCustomLocal = providerType == io.github.lordofpolls.shellwave.core.ai.AiProviderType.CUSTOM_OPENAI_COMPATIBLE

    fun persistConfig(
        type: io.github.lordofpolls.shellwave.core.ai.AiProviderType = providerType,
        url: String = baseUrl.trim(),
        model: String = modelId.trim(),
        refine: Boolean = refinement,
    ) {
        prefs.putString("ai.providerType", type.name)
        prefs.putString("ai.baseUrl", url)
        prefs.putString("ai.modelId", model)
        prefs.putBoolean("ai.promptRefinementEnabled", refine)
        prefs.putBoolean("ai.autoSessionDigestEnabled", false)
        prefs.putBoolean("ai.remoteDigestConfirmed", false)
        onChanged?.invoke()
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        if (showHeader) {
            SectionLabel("AI assistance (opt-in)")
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
        ) {
            listOf(
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED to "Disabled",
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER to "OpenRouter",
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.CUSTOM_OPENAI_COMPATIBLE to "Custom / local",
            ).forEach { (value, label) ->
                ActionTrayChip(
                    label = label,
                    selected = providerType == value,
                    onClick = {
                        val wasDisabled = providerType == io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED
                        providerType = value
                        saveNote = null
                        saveError = false
                        testResult = null
                        when (value) {
                            io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER -> {
                                if (baseUrl.isBlank() || io.github.lordofpolls.shellwave.core.ai.AiProviderConfig.isLoopbackUrl(baseUrl)) {
                                    baseUrl = io.github.lordofpolls.shellwave.core.ai.OPENROUTER_BASE_URL
                                }
                                if (modelId.isBlank()) {
                                    modelId = io.github.lordofpolls.shellwave.core.ai.OPENROUTER_DEFAULT_MODEL
                                }
                                if (wasDisabled) refinement = true
                            }
                            io.github.lordofpolls.shellwave.core.ai.AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> {
                                val firstLocal = io.github.lordofpolls.shellwave.core.ai.LOCAL_AI_PRESETS.first()
                                if (baseUrl.isBlank() || baseUrl.trim() == io.github.lordofpolls.shellwave.core.ai.OPENROUTER_BASE_URL) {
                                    baseUrl = firstLocal.baseUrl
                                }
                                if (modelId.isBlank() || modelId.trim() == io.github.lordofpolls.shellwave.core.ai.OPENROUTER_DEFAULT_MODEL) {
                                    modelId = firstLocal.defaultModel
                                }
                                if (wasDisabled) refinement = true
                            }
                            io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED -> {
                                oauthJob?.cancel()
                                oauthJob = null
                                prefs.putString("ai.providerType", value.name)
                                onChanged?.invoke()
                            }
                        }
                    },
                )
            }
        }
        if (providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED) {
            if (isOpenRouter) {
                val (statusLabel, statusColor) = when {
                    keyStored && validationError == null && refinement -> "Ready" to StatusColors.ok()
                    !keyStored -> "Needs API key" to StatusColors.warn()
                    else -> "Check settings" to StatusColors.warn()
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = statusColor.copy(alpha = 0.14f),
                    ) {
                        Text(
                            statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (vaultLocked && onUnlockVault != null) {
                        TextButton(onClick = onUnlockVault) { Text("Unlock vault") }
                    }
                }
                Text(
                    "One OpenRouter account gives access to free ($0) and pay-as-you-go models. Prompts are only sent when you click Refine or Cmd.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (vaultLocked) {
                    Text(
                        "You'll be prompted to create or unlock the vault when saving your key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SectionLabel("1. Connect account")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                ) {
                    if (onConnectOpenRouter != null) {
                        Button(
                            enabled = oauthJob == null,
                            onClick = {
                                saveNote = "Waiting for browser sign-in…"
                                saveError = false
                                testResult = null
                                oauthJob = scope.launch {
                                    try {
                                        onConnectOpenRouter().fold(
                                            onSuccess = { key ->
                                                val resolvedUrl = baseUrl.trim().ifBlank {
                                                    io.github.lordofpolls.shellwave.core.ai.OPENROUTER_BASE_URL
                                                }
                                                val resolvedModel = modelId.trim().ifBlank {
                                                    io.github.lordofpolls.shellwave.core.ai.OPENROUTER_DEFAULT_MODEL
                                                }
                                                baseUrl = resolvedUrl
                                                modelId = resolvedModel
                                                refinement = true
                                                persistConfig(
                                                    type = io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER,
                                                    url = resolvedUrl,
                                                    model = resolvedModel,
                                                    refine = true,
                                                )
                                                runCatching { onSaveApiKey(key) }.fold(
                                                    onSuccess = {
                                                        apiKey = ""
                                                        keyStored = true
                                                        saveNote = "Connected with OpenRouter — key sealed in vault."
                                                        saveError = false
                                                    },
                                                    onFailure = { err ->
                                                        if (err is VaultActionDeferredException) {
                                                            apiKey = ""
                                                            saveNote = "Create or unlock the vault to finish saving your API key."
                                                            saveError = false
                                                        } else {
                                                            saveNote = "Could not seal API key in vault: ${err.message}"
                                                            saveError = true
                                                        }
                                                    },
                                                )
                                            },
                                            onFailure = { err ->
                                                if (err !is kotlinx.coroutines.CancellationException) {
                                                    saveNote = err.message ?: "OpenRouter sign-in failed."
                                                    saveError = true
                                                }
                                            },
                                        )
                                    } finally {
                                        oauthJob = null
                                    }
                                }
                            },
                        ) { Text("Sign in with OpenRouter") }
                    }
                    if (oauthJob != null) {
                        OutlinedButton(
                            onClick = {
                                oauthJob?.cancel()
                                oauthJob = null
                                saveNote = "Sign-in cancelled."
                                saveError = false
                            },
                        ) { Text("Cancel") }
                    }
                    if (onOpenUrl != null) {
                        TextButton(
                            onClick = { onOpenUrl(io.github.lordofpolls.shellwave.core.ai.OPENROUTER_KEYS_PAGE_URL) },
                        ) { Text("Get a free key") }
                    }
                    if (keyStored && onClearApiKey != null) {
                        TextButton(
                            onClick = {
                                onClearApiKey()
                                keyStored = false
                                testResult = null
                                saveNote = "Saved key removed."
                                saveError = false
                                onChanged?.invoke()
                            },
                        ) { Text("Clear key") }
                    }
                }
                SectionLabel("2. Pick a model")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                ) {
                    io.github.lordofpolls.shellwave.core.ai.OPENROUTER_MODEL_PRESETS.forEach { preset ->
                        ActionTrayChip(
                            label = preset.label,
                            selected = modelId.trim() == preset.id,
                            onClick = {
                                modelId = preset.id
                                testResult = null
                            },
                        )
                    }
                }
                io.github.lordofpolls.shellwave.core.ai.OPENROUTER_MODEL_PRESETS
                    .firstOrNull { it.id == modelId.trim() }
                    ?.let { preset ->
                        Text(
                            preset.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                if (onOpenUrl != null) {
                    TextButton(
                        onClick = { onOpenUrl(io.github.lordofpolls.shellwave.core.ai.OPENROUTER_MODELS_PAGE_URL) },
                    ) { Text("Browse all models") }
                }
            }
            if (isCustomLocal) {
                SectionLabel("Local server presets")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                ) {
                    io.github.lordofpolls.shellwave.core.ai.LOCAL_AI_PRESETS.forEach { preset ->
                        ActionTrayChip(
                            label = preset.label,
                            selected = baseUrl.trim() == preset.baseUrl,
                            onClick = {
                                baseUrl = preset.baseUrl
                                modelId = preset.defaultModel
                                testResult = null
                            },
                        )
                    }
                }
            }
            DesktopTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; testResult = null },
                label = "Base URL",
                placeholder = io.github.lordofpolls.shellwave.core.ai.OPENROUTER_BASE_URL,
                isError = validationError != null && !baseUrl.isBlank(),
            )
            DesktopTextField(
                value = modelId,
                onValueChange = { modelId = it; testResult = null },
                label = "Model ID",
                placeholder = if (isOpenRouter) io.github.lordofpolls.shellwave.core.ai.OPENROUTER_DEFAULT_MODEL else null,
            )
            DesktopTextField(
                value = apiKey,
                onValueChange = { apiKey = it; testResult = null },
                label = "API key",
                placeholder = if (isOpenRouter) "sk-or-v1-…" else null,
                password = true,
                supportingText = when {
                    keyStored -> "Key saved in vault — leave blank to keep it."
                    isOpenRouter -> "Paste an OpenRouter key (sk-or-v1-…) or use Sign in above."
                    else -> "Optional for local servers. Sealed into the vault on save."
                },
            )
            DesktopSettingsSwitch(
                title = "Prompt refinement",
                description = "Polish prompts and translate requests to shell commands.",
                checked = refinement,
                onCheckedChange = { refinement = it },
            )
            if (isRemote && refinement) {
                Text(
                    "Privacy: prompt text is sent to ${config.baseUrl} and leaves this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            validationError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
            ) {
                Button(
                    enabled = validationError == null,
                    onClick = {
                        persistConfig()
                        val keyToSave = apiKey.trim()
                        scope.launch {
                            if (keyToSave.isNotEmpty()) {
                                runCatching { onSaveApiKey(keyToSave) }.fold(
                                    onSuccess = {
                                        apiKey = ""
                                        keyStored = true
                                        saveNote = "Saved (key sealed in vault)."
                                        saveError = false
                                        onChanged?.invoke()
                                    },
                                    onFailure = { err ->
                                        if (err is VaultActionDeferredException) {
                                            apiKey = ""
                                            saveNote = "Create or unlock the vault to finish saving your API key."
                                            saveError = false
                                        } else {
                                            saveNote = "Settings saved, but could not seal API key: ${err.message}"
                                            saveError = true
                                        }
                                    },
                                )
                            } else {
                                saveNote = "Saved."
                                saveError = false
                            }
                        }
                    },
                ) { Text("Save AI settings") }
                if (onTestConnection != null) {
                    val canTest = validationError == null && !testing &&
                        (!isOpenRouter || keyStored || apiKey.isNotBlank())
                    OutlinedButton(
                        enabled = canTest,
                        onClick = {
                            testing = true
                            testResult = null
                            val candidateKey = apiKey.trim().takeIf { it.isNotEmpty() }
                            scope.launch {
                                try {
                                    testResult = onTestConnection(config, candidateKey)
                                } finally {
                                    testing = false
                                }
                            }
                        },
                    ) { Text(if (testing) "Testing…" else "Test connection") }
                }
            }
            testResult?.let { res ->
                Text(
                    res.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (res.ok) StatusColors.ok() else MaterialTheme.colorScheme.error,
                )
            }
            saveNote?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (saveError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun redactSecrets(text: String, secrets: List<String>): String =
    secrets.fold(text) { acc, s -> if (s.isEmpty()) acc else acc.replace(s, "[REDACTED]") }

/**
 * Saved-scripts dialog for one host (T044): run CAPTURE-mode scripts through the shared
 * `ScriptRunner`, substitute `{{params}}` (SECRET values redacted from persisted output),
 * record `ScriptRunEntity` history, and create simple new scripts. Full editor parity remains
 * with [DesktopScriptEditorDialog].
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
    initialScriptId: Long? = null,
) {
    val scope = rememberCoroutineScope()
    val preselected = remember(initialScriptId, scripts) {
        initialScriptId?.let { id -> scripts.firstOrNull { it.id == id } }
    }
    var runningScript by remember(initialScriptId) { mutableStateOf(preselected) }
    var paramValues by remember(initialScriptId) {
        mutableStateOf(
            preselected?.let { script ->
                io.github.lordofpolls.shellwave.feature.scripts.decodeParams(script.paramsJson)
                    .associate { it.name to "" }
            }.orEmpty(),
        )
    }
    var resultText by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newSnippet by remember { mutableStateOf("") }
    var confirmed by remember(initialScriptId) { mutableStateOf(preselected?.confirmBeforeRun != true) }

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
                            paramValues = io.github.lordofpolls.shellwave.feature.scripts
                                .decodeParams(script.paramsJson)
                                .associate { it.name to "" }
                        }, icon = Icons.Outlined.PlayArrow)
                    }
                }

                runningScript?.let { script ->
                    val defs = io.github.lordofpolls.shellwave.feature.scripts.decodeParams(script.paramsJson)
                    SettingsGroup(title = "Run “${script.name}”") {
                        defs.forEach { def ->
                            DesktopTextField(
                                value = paramValues[def.name] ?: "",
                                onValueChange = { paramValues = paramValues + (def.name to it) },
                                label = def.label,
                                password = def.type == io.github.lordofpolls.shellwave.feature.scripts.ParamType.SECRET,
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
                                    val secrets = defs
                                        .filter { it.type == io.github.lordofpolls.shellwave.feature.scripts.ParamType.SECRET }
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
 * Desktop script creator/editor dialog supporting template prefill (`ScriptTemplates.ALL`),
 * mode selection, target host selection, `{{param}}` metadata preservation, confirmation flag,
 * and accent color presets matching Android's `ScriptEditorScreen`.
 */
@Composable
internal fun DesktopScriptEditorDialog(
    hosts: List<HostEntity>,
    existing: ScriptEntity? = null,
    prefill: io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplate? = null,
    onSave: (ScriptEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val seed = remember(existing?.id, prefill?.name) { existing ?: prefill?.toEntity() }
    var name by remember(seed) { mutableStateOf(seed?.name.orEmpty()) }
    var snippet by remember(seed) { mutableStateOf(seed?.snippet.orEmpty()) }
    var mode by remember(seed) {
        mutableStateOf(
            runCatching {
                io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.valueOf(seed?.mode.orEmpty())
            }.getOrDefault(io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.CAPTURE),
        )
    }
    var targetHostId by remember(seed) { mutableStateOf(seed?.targetHostId) }
    var confirmBeforeRun by remember(seed) { mutableStateOf(seed?.confirmBeforeRun ?: false) }
    var color by remember(seed) {
        mutableStateOf(seed?.color ?: io.github.lordofpolls.shellwave.feature.scripts.ScriptColor.DEFAULT)
    }
    val initialParamsByName = remember(seed) {
        io.github.lordofpolls.shellwave.feature.scripts.decodeParams(seed?.paramsJson.orEmpty())
            .associateBy { it.name }
    }
    val detectedParams = remember(snippet) {
        io.github.lordofpolls.shellwave.core.util.extractParamNames(snippet)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) "Edit script" else "New script") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            ) {
                DesktopTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Name",
                    autoFocus = true,
                )
                SectionLabel("Mode")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                ) {
                    io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.entries.forEach { candidate ->
                        val label = when (candidate) {
                            io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.CAPTURE -> "Capture"
                            io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.ATTACH -> "Attach"
                            io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.SEND_TO_CURRENT -> "Send to session"
                        }
                        ActionTrayChip(
                            label = label,
                            selected = mode == candidate,
                            onClick = { mode = candidate },
                        )
                    }
                }
                if (mode != io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.SEND_TO_CURRENT) {
                    SectionLabel("Target host")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    ) {
                        ActionTrayChip(
                            label = "Ask each run",
                            selected = targetHostId == null,
                            onClick = { targetHostId = null },
                        )
                        hosts.forEach { host ->
                            ActionTrayChip(
                                label = host.label ?: host.hostname,
                                selected = targetHostId == host.id,
                                onClick = { targetHostId = host.id },
                            )
                        }
                    }
                }
                DesktopTextField(
                    value = snippet,
                    onValueChange = { snippet = it },
                    label = "Snippet",
                    placeholder = "{{param}} supported",
                    singleLine = false,
                )
                if (detectedParams.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    ) {
                        detectedParams.forEach { paramName ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                MachineText(
                                    "{{$paramName}}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { confirmBeforeRun = !confirmBeforeRun },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = confirmBeforeRun,
                        onCheckedChange = { confirmBeforeRun = it },
                    )
                    Text("Confirm before running", style = MaterialTheme.typography.bodyMedium)
                }
                SectionLabel("Accent colour")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    io.github.lordofpolls.shellwave.feature.scripts.ScriptColor.PRESETS.forEach { preset ->
                        val selected = color == preset
                        Surface(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { color = preset },
                            shape = CircleShape,
                            color = androidx.compose.ui.graphics.Color(preset),
                            border = if (selected) {
                                androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
                            } else {
                                null
                            },
                        ) {}
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && snippet.isNotBlank(),
                onClick = {
                    val encoded = io.github.lordofpolls.shellwave.feature.scripts.encodeParams(
                        detectedParams.map { paramName ->
                            initialParamsByName[paramName]
                                ?: io.github.lordofpolls.shellwave.feature.scripts.ScriptParam(paramName)
                        },
                    )
                    onSave(
                        ScriptEntity(
                            id = existing?.id ?: 0L,
                            name = name.trim(),
                            icon = existing?.icon,
                            color = color,
                            targetHostId = if (mode == io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.SEND_TO_CURRENT) {
                                null
                            } else {
                                targetHostId
                            },
                            snippet = snippet,
                            mode = mode.name,
                            disconnectAfter = existing?.disconnectAfter ?: false,
                            paramsJson = encoded,
                            confirmBeforeRun = confirmBeforeRun,
                            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                        ),
                    )
                },
            ) {
                Text(if (existing != null) "Save script" else "Add script")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Offers saved host(s) when a Quick Connect target matches existing entries (matching Android's
 * `QuickConnectSavedHostDialog`).
 */
@Composable
internal fun DesktopQuickConnectSavedHostDialog(
    target: io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget,
    matches: List<HostEntity>,
    onUseSaved: (HostEntity) -> Unit,
    onEnterPassword: () -> Unit,
    onCancel: () -> Unit,
) {
    val single = matches.singleOrNull()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (single != null) "Use saved host?" else "Several saved hosts match") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MachineText(
                    "${target.username}@${target.host}:${target.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (single != null) {
                    val display = single.label?.takeIf { it.isNotBlank() }
                        ?: "${single.username}@${single.hostname}:${single.port}"
                    Text("$display is already saved. Connect with its saved settings?")
                } else {
                    Text("Pick one to connect with, or enter a password to connect as typed.")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        matches.forEach { host ->
                            val display = host.label?.takeIf { it.isNotBlank() }
                                ?: "${host.username}@${host.hostname}:${host.port}"
                            Surface(
                                shape = RoundedCornerShape(DesktopRadii.chip),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(DesktopRadii.chip))
                                    .clickable { onUseSaved(host) },
                            ) {
                                Text(
                                    display,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (single != null) {
                Button(onClick = { onUseSaved(single) }) { Text("Use saved") }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = onEnterPassword) { Text("Enter password") }
            }
        },
    )
}

/**
 * Quick Connect password prompt for Desktop (matching Android's `QuickConnectPasswordDialog`).
 * "Save host and password" always starts unchecked so unsaved connections stay ephemeral unless opted in.
 */
@Composable
internal fun DesktopQuickConnectPasswordDialog(
    target: io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget,
    tailscaleRunning: Boolean = false,
    defaultUseTailscale: Boolean = false,
    onCancel: () -> Unit,
    onConnect: (password: String, save: Boolean, useTailscale: Boolean) -> Unit,
) {
    var password by remember(target) { mutableStateOf("") }
    var save by remember(target) { mutableStateOf(false) }
    var useTailscale by remember(target, defaultUseTailscale) { mutableStateOf(defaultUseTailscale) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Connect") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MachineText(
                    "${target.username}@${target.host}:${target.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DesktopTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password",
                    password = true,
                    autoFocus = true,
                    onSubmit = { onConnect(password, save, useTailscale) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { save = !save },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(checked = save, onCheckedChange = { save = it })
                    Text("Save host and password", style = MaterialTheme.typography.bodyMedium)
                }
                if (tailscaleRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { useTailscale = !useTailscale },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = useTailscale, onCheckedChange = { useTailscale = it })
                        Text("Route via Tailscale", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConnect(password, save, useTailscale) }) { Text("Connect") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
                    ) {
                        listOf("LOCAL", "REMOTE", "DYNAMIC").forEach { candidate ->
                            ActionTrayChip(
                                label = candidate,
                                selected = type == candidate,
                                onClick = { type = candidate },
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

/**
 * Lists and removes trusted host keys from `known_hosts` (Android `KnownHostsScreen` parity).
 * Keys are only added via the TOFU gate on connect.
 */
@Composable
fun DesktopKnownHostsDialog(
    knownHostsFile: java.io.File,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<io.github.lordofpolls.shellwave.ssh.KnownHostRow>>(emptyList()) }
    var filter by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { io.github.lordofpolls.shellwave.ssh.listKnownHosts(knownHostsFile) }
        }.onSuccess {
            rows = it
            errorMessage = null
        }.onFailure { err ->
            errorMessage = "Couldn't read trusted host keys: ${err.message ?: "error"}"
        }
    }

    LaunchedEffect(knownHostsFile) { reload() }

    val filtered = remember(rows, filter) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) rows else rows.filter {
            it.hostDisplay.lowercase().contains(q) ||
                it.keyType.lowercase().contains(q) ||
                it.fingerprint.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trusted host keys") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchField(filter, { filter = it }, placeholder = "Filter host, type or fingerprint…")
                errorMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                statusMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (filtered.isEmpty()) {
                    Text(
                        if (rows.isEmpty()) {
                            "No trusted host keys yet. Keys are added when you approve a host fingerprint on first connect."
                        } else {
                            "No trusted host keys match \"$filter\"."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.line }) { row ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            row.hostDisplay,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        MachineText(
                                            row.keyType,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        io.github.lordofpolls.shellwave.ui.design.FingerprintBlock(row.fingerprint)
                                    }
                                    IconAction(
                                        Icons.Outlined.Delete,
                                        "Remove ${row.hostDisplay}",
                                        onClick = {
                                            scope.launch {
                                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    runCatching {
                                                        io.github.lordofpolls.shellwave.ssh.removeKnownHost(knownHostsFile, row.line)
                                                    }
                                                }.onSuccess {
                                                    statusMessage = "Removed ${row.hostDisplay}."
                                                    reload()
                                                }.onFailure { err ->
                                                    errorMessage = "Remove failed: ${err.message ?: "error"}"
                                                }
                                            }
                                        },
                                        tint = MaterialTheme.colorScheme.error,
                                    )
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
