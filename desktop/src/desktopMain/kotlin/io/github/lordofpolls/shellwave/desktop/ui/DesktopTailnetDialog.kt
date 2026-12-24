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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.net.BackendPingResult
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.DesktopTailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import io.github.lordofpolls.shellwave.ssh.normalizeTmuxSessionName
import io.github.lordofpolls.shellwave.ssh.validateTmuxSessionName
import io.github.lordofpolls.shellwave.ui.design.ChromeMonoFontFamily
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.ok
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private fun BackendTailscalePeer.pathBadge(): Pair<String, Boolean>? =
    when {
        curAddr.isNotBlank() -> "Direct" to true
        relay.isNotBlank() -> "DERP ${relay.trim().uppercase(Locale.ROOT)}" to false
        else -> null
    }

private fun BackendPingResult.summaryLabel(): String {
    error?.takeIf { it.isNotBlank() }?.let { return it }
    val ms = latencyMs.roundToInt().coerceAtLeast(0)
    return when {
        direct -> "Direct · $ms ms"
        derpRegionCode.isNotBlank() -> "DERP ${derpRegionCode.uppercase(Locale.ROOT)} · $ms ms"
        derpRegionId > 0 -> "DERP #$derpRegionId · $ms ms"
        peerRelay.isNotBlank() -> "Peer relay · $ms ms"
        else -> "$ms ms"
    }
}

private fun BackendTailscalePeer.lookupKey(): String = id.ifBlank { primaryAddress }

@Composable
internal fun DesktopTailnetPeersDialog(
    backend: TailscaleBackend,
    prefs: KeyValueStore,
    clipboard: PlatformClipboard,
    linkOpener: PlatformLinkOpener,
    onConnectPeer: (hostname: String, port: Int, username: String, useTailscaleSsh: Boolean, password: String) -> Unit,
    onSavePeer: suspend (
        label: String,
        hostname: String,
        port: Int,
        username: String,
        useTailscaleSsh: Boolean,
        password: String,
    ) -> Result<Unit>,
    onDismiss: () -> Unit,
    onRefresh: (suspend () -> Unit)? = null,
    defaultResilientSession: Boolean = true,
    onResilientSelectionChanged: ((Boolean) -> Unit)? = null,
    onTmuxSessionSelectionChanged: ((String?) -> Unit)? = null,
) {
    val status by backend.status.collectAsState()
    val peers by backend.peers.collectAsState()
    val forwards by backend.forwards.collectAsState()
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    var copiedAuthUrl by remember { mutableStateOf(false) }
    var selectedPeer by remember { mutableStateOf<BackendTailscalePeer?>(null) }
    val pingResults = remember { mutableStateMapOf<String, BackendPingResult>() }

    suspend fun refreshPeers() {
        if (onRefresh != null) {
            onRefresh()
        } else if (backend is DesktopTailscaleBackend) {
            backend.refreshPeers()
        }
    }

    LaunchedEffect(status.isRunning) {
        if (status.isRunning) {
            refreshPeers()
        }
    }

    val filteredPeers = remember(peers, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            peers
        } else {
            peers.filter { peer ->
                peer.hostName.lowercase(Locale.ROOT).contains(q) ||
                    peer.dnsName.lowercase(Locale.ROOT).contains(q) ||
                    peer.os.lowercase(Locale.ROOT).contains(q) ||
                    peer.ips.any { it.lowercase(Locale.ROOT).contains(q) } ||
                    peer.primaryRoutes.any { it.lowercase(Locale.ROOT).contains(q) }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Hub,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                ) {
                    Text("Tailnet Devices", style = MaterialTheme.typography.titleMedium)
                    val subtitle = when {
                        status.isRunning -> listOfNotNull(
                            status.selfIp?.takeIf { it.isNotBlank() },
                            status.tailnetName?.takeIf { it.isNotBlank() },
                        ).joinToString(" • ").ifBlank { "Connected" }
                        status.needsLogin -> "Sign in required"
                        else -> status.state
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status.isRunning) {
                    IconButton(onClick = { scope.launch { refreshPeers() } }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh tailnet devices")
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                status.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                actionError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (forwards.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Active Tailnet Web Previews",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                forwards.forEach { fwd ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(
                                                start = 10.dp,
                                                end = 4.dp,
                                                top = 4.dp,
                                                bottom = 4.dp,
                                            ),
                                        ) {
                                            Text(
                                                text = "${fwd.targetHost}:${fwd.targetPort} → :${fwd.localPort}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = ChromeMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.clickable {
                                                    val url = "http://127.0.0.1:${fwd.localPort}"
                                                    scope.launch {
                                                        val opened = linkOpener.openExternalUrl(url)
                                                        if (!opened) {
                                                            actionError = "Could not open browser for $url"
                                                        }
                                                    }
                                                },
                                            )
                                            IconButton(
                                                onClick = { scope.launch { backend.stopTcpForward(fwd.localPort) } },
                                                modifier = Modifier.size(22.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Close,
                                                    contentDescription = "Stop preview",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!status.isRunning) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (status.needsLogin) {
                                    "Authorize this device to browse peers and connect over MagicDNS."
                                } else {
                                    "Start embedded Tailscale to browse tailnet devices and connect over MagicDNS."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            status.authUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                MachineText(
                                    text = url,
                                    style = MaterialTheme.typography.bodySmall,
                                    softWrap = true,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (!status.isActive) {
                                    Button(
                                        onClick = {
                                            actionError = null
                                            TailscalePreferences.setEnabled(prefs, true)
                                            scope.launch {
                                                backend.start(
                                                    TailscaleConfig(
                                                        enabled = true,
                                                        hostname = TailscalePreferences.getHostname(prefs),
                                                        controlUrl = TailscalePreferences.getControlUrl(prefs),
                                                        authKeyPresent = prefs.getBoolean("tailscale.authKeyPresent", false),
                                                    ),
                                                ).onFailure { err ->
                                                    actionError = err.message ?: err.javaClass.simpleName
                                                }
                                            }
                                        },
                                    ) {
                                        Text("Connect Tailscale")
                                    }
                                }
                                status.authUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                    Button(
                                        onClick = {
                                            actionError = null
                                            scope.launch {
                                                val opened = linkOpener.openExternalUrl(url)
                                                if (!opened) {
                                                    actionError = "Could not open browser. Copy the sign-in URL instead."
                                                }
                                            }
                                        },
                                    ) {
                                        Text("Sign in")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.copyText("Tailscale Sign-In", url)
                                            copiedAuthUrl = true
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(if (copiedAuthUrl) "Copied URL" else "Copy URL")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    SearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Filter tailnet devices",
                    )
                    if (filteredPeers.isEmpty()) {
                        Text(
                            text = if (peers.isEmpty()) {
                                "No peers found on this tailnet yet."
                            } else {
                                "No peers match \"$searchQuery\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filteredPeers, key = { it.lookupKey() }) { peer ->
                                DesktopPeerCard(
                                    peer = peer,
                                    pingResult = pingResults[peer.lookupKey()],
                                    onClick = { selectedPeer = peer },
                                )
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

    selectedPeer?.let { peer ->
        DesktopPeerConnectDialog(
            peer = peer,
            initialPingResult = pingResults[peer.lookupKey()],
            onPing = { target ->
                val result = backend.pingPeer(target)
                pingResults[peer.lookupKey()] = result
                result
            },
            onOpenWebPreview = { port, scheme ->
                scope.launch {
                    backend.startTcpForward(peer.primaryAddress, port).fold(
                        onSuccess = { localPort ->
                            val url = "$scheme://127.0.0.1:$localPort"
                            val opened = linkOpener.openExternalUrl(url)
                            if (!opened) {
                                actionError = "Web preview ready at $url (could not launch browser)."
                            }
                        },
                        onFailure = { err ->
                            actionError = "Preview failed: ${err.message ?: "cannot forward port $port"}"
                        },
                    )
                }
            },
            onDismiss = { selectedPeer = null },
            defaultResilientSession = defaultResilientSession,
            onConnect = { username, port, useTsSsh, password, resilient, tmuxSessionName ->
                onResilientSelectionChanged?.invoke(resilient)
                onTmuxSessionSelectionChanged?.invoke(if (resilient) tmuxSessionName else null)
                selectedPeer = null
                onDismiss()
                onConnectPeer(peer.primaryAddress, port, username, useTsSsh, password)
            },
            onSave = { username, port, useTsSsh, password, resilient, tmuxSessionName ->
                onResilientSelectionChanged?.invoke(resilient)
                onTmuxSessionSelectionChanged?.invoke(if (resilient) tmuxSessionName else null)
                val res = onSavePeer(
                    peer.hostName.ifBlank { peer.primaryAddress },
                    peer.primaryAddress,
                    port,
                    username,
                    useTsSsh,
                    password,
                )
                if (res.isSuccess) {
                    selectedPeer = null
                }
                res
            },
        )
    }
}

@Composable
private fun DesktopPeerCard(
    peer: BackendTailscalePeer,
    pingResult: BackendPingResult?,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (peer.online) StatusColors.ok() else MaterialTheme.colorScheme.outlineVariant),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = peer.hostName.ifBlank { peer.primaryAddress },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val ipLabel = peer.ips.firstOrNull { !it.contains(':') } ?: peer.ips.firstOrNull().orEmpty()
                val detail = listOfNotNull(
                    ipLabel.takeIf { it.isNotBlank() },
                    peer.os.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                if (detail.isNotBlank()) {
                    MachineText(detail, style = MaterialTheme.typography.bodySmall)
                }
                val pathBadge = peer.pathBadge()
                val hasMeta = pathBadge != null || pingResult != null || peer.primaryRoutes.isNotEmpty()
                if (hasMeta) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (pingResult != null) {
                            DesktopPeerMetaBadge(
                                text = pingResult.summaryLabel(),
                                highlighted = pingResult.direct,
                                isError = !pingResult.isSuccess,
                            )
                        } else if (peer.online && pathBadge != null) {
                            DesktopPeerMetaBadge(
                                text = pathBadge.first,
                                highlighted = pathBadge.second,
                            )
                        }
                        peer.primaryRoutes.take(2).forEach { cidr ->
                            DesktopPeerMetaBadge(text = cidr, highlighted = false, monospace = true)
                        }
                        if (peer.primaryRoutes.size > 2) {
                            DesktopPeerMetaBadge(text = "+${peer.primaryRoutes.size - 2} routes", highlighted = false)
                        }
                    }
                }
            }
            if (peer.sshHostKeys) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "SSH",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopPeerMetaBadge(
    text: String,
    highlighted: Boolean,
    monospace: Boolean = false,
    isError: Boolean = false,
) {
    val container = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = container,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = if (monospace) ChromeMonoFontFamily else null,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun DesktopPeerConnectDialog(
    peer: BackendTailscalePeer,
    initialPingResult: BackendPingResult?,
    onPing: suspend (target: String) -> BackendPingResult,
    onOpenWebPreview: (port: Int, scheme: String) -> Unit,
    onDismiss: () -> Unit,
    onConnect: (
        username: String,
        port: Int,
        useTailscaleSsh: Boolean,
        password: String,
        resilientSession: Boolean,
        tmuxSessionName: String?,
    ) -> Unit,
    onSave: suspend (
        username: String,
        port: Int,
        useTailscaleSsh: Boolean,
        password: String,
        resilientSession: Boolean,
        tmuxSessionName: String?,
    ) -> Result<Unit>,
    defaultResilientSession: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val defaultUser = remember {
        System.getProperty("user.name")?.takeIf { it.isNotBlank() } ?: "root"
    }
    var username by remember(peer.lookupKey()) { mutableStateOf(defaultUser) }
    var portText by remember(peer.lookupKey()) { mutableStateOf("22") }
    var useTailscaleSsh by remember(peer.lookupKey()) { mutableStateOf(true) }
    var resilientSession by remember(peer.lookupKey()) { mutableStateOf(defaultResilientSession) }
    var tmuxSessionName by remember(peer.lookupKey()) { mutableStateOf("") }
    var password by remember(peer.lookupKey()) { mutableStateOf("") }
    var pingInProgress by remember(peer.lookupKey()) { mutableStateOf(false) }
    var latestPing by remember(peer.lookupKey()) { mutableStateOf(initialPingResult) }
    var previewExpanded by remember(peer.lookupKey()) { mutableStateOf(false) }
    var previewPortText by remember(peer.lookupKey()) { mutableStateOf("3000") }
    var previewHttps by remember(peer.lookupKey()) { mutableStateOf(false) }
    var saving by remember(peer.lookupKey()) { mutableStateOf(false) }
    var saveError by remember(peer.lookupKey()) { mutableStateOf<String?>(null) }

    val portInt = portText.toIntOrNull()
    val tmuxSessionNameError = if (resilientSession) validateTmuxSessionName(tmuxSessionName) else null
    val valid = username.isNotBlank() && portInt != null && portInt in 1..65535 &&
        tmuxSessionNameError == null &&
        (useTailscaleSsh || password.isNotEmpty())
    val previewPortInt = previewPortText.toIntOrNull()?.takeIf { it in 1..65535 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(peer.hostName.ifBlank { peer.primaryAddress }) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MachineText(peer.primaryAddress)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilledTonalButton(
                        enabled = !pingInProgress && peer.online,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        onClick = {
                            pingInProgress = true
                            scope.launch {
                                latestPing = onPing(peer.primaryAddress)
                                pingInProgress = false
                            }
                        },
                    ) {
                        if (pingInProgress) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Spacer(Modifier.size(5.dp))
                        Text("Ping", style = MaterialTheme.typography.labelMedium)
                    }

                    if (peer.online) {
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = { previewExpanded = !previewExpanded },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.size(5.dp))
                            Text("Web UI", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                latestPing?.let { ping ->
                    val detail = listOfNotNull(
                        ping.summaryLabel(),
                        ping.endpoint.takeIf { ping.direct && it.isNotBlank() },
                    ).joinToString(" · ")
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = ChromeMonoFontFamily,
                        color = if (ping.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }

                if (previewExpanded) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DesktopTextField(
                                    value = previewPortText,
                                    onValueChange = { previewPortText = it.filter(Char::isDigit).take(5) },
                                    label = "Web port",
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { previewHttps = !previewHttps }) {
                                    Text(if (previewHttps) "HTTPS" else "HTTP")
                                }
                                Button(
                                    enabled = previewPortInt != null,
                                    onClick = {
                                        previewPortInt?.let { p ->
                                            onOpenWebPreview(p, if (previewHttps) "https" else "http")
                                        }
                                    },
                                ) {
                                    Text("Open")
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(80, 3000, 5173, 8080).forEach { quickPort ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { previewPortText = quickPort.toString() },
                                    ) {
                                        Text(
                                            text = ":$quickPort",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = ChromeMonoFontFamily,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (peer.primaryRoutes.isNotEmpty()) {
                    Text(
                        text = "Advertised subnets: ${peer.primaryRoutes.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = ChromeMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                DesktopTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = "Username",
                )
                DesktopTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = "Port",
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(checked = useTailscaleSsh, onCheckedChange = { useTailscaleSsh = it })
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Use Tailscale SSH (keyless)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Authenticates via tailnet identity without a password or key.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!useTailscaleSsh) {
                    DesktopTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Password",
                        password = true,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(checked = resilientSession, onCheckedChange = { resilientSession = it })
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Resilient session (tmux)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Reattaches to the same tmux session after reconnect.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (resilientSession) {
                    DesktopTextField(
                        value = tmuxSessionName,
                        onValueChange = { tmuxSessionName = it },
                        label = "tmux session name (optional)",
                        placeholder = "shellsurge",
                        isError = tmuxSessionNameError != null,
                        supportingText = tmuxSessionNameError ?: "Leave blank for 'shellsurge'.",
                    )
                }
                saveError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = valid && !saving,
                    onClick = {
                        saving = true
                        saveError = null
                        scope.launch {
                            onSave(
                                username.trim(),
                                portInt!!,
                                useTailscaleSsh,
                                password,
                                resilientSession,
                                if (resilientSession) normalizeTmuxSessionName(tmuxSessionName) else null,
                            )
                                .onFailure { err ->
                                    saveError = err.message ?: "Could not save host"
                                }
                            saving = false
                        }
                    },
                ) {
                    Text("Save")
                }
                Button(
                    enabled = valid && !saving,
                    onClick = {
                        onConnect(
                            username.trim(),
                            portInt!!,
                            useTailscaleSsh,
                            password,
                            resilientSession,
                            if (resilientSession) normalizeTmuxSessionName(tmuxSessionName) else null,
                        )
                    },
                ) {
                    Text("Connect")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
