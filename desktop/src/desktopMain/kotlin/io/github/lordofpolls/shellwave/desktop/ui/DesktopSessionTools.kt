@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.net.BackendForward
import io.github.lordofpolls.shellwave.core.net.TailscaleWebTarget
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.session.RemoteGitRepoSnapshot
import io.github.lordofpolls.shellwave.session.RemoteListeningPort
import io.github.lordofpolls.shellwave.session.RemoteTmuxInspectResult
import io.github.lordofpolls.shellwave.session.RemoteTmuxWindow
import io.github.lordofpolls.shellwave.ssh.resolveTmuxSessionName
import io.github.lordofpolls.shellwave.ssh.validateTmuxSessionName
import io.github.lordofpolls.shellwave.terminal.LinkType
import io.github.lordofpolls.shellwave.terminal.LocalhostCallbackInfo
import io.github.lordofpolls.shellwave.terminal.TerminalLink
import io.github.lordofpolls.shellwave.terminal.detectLocalhostCallback
import io.github.lordofpolls.shellwave.terminal.extractFileUriPath
import io.github.lordofpolls.shellwave.terminal.groupSessionLinks
import io.github.lordofpolls.shellwave.terminal.linkDisplayTitle
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.ChromeMonoFontFamily
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.ok
import kotlinx.coroutines.launch

// ---- 1. Inline Terminal Search Bar --------------------------------------------------------------

@Composable
fun DesktopTerminalSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCount: Int,
    activeIndex: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(DesktopRadii.chip),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    event.key == Key.Escape -> { onClose(); true }
                                    event.key == Key.Enter && event.isShiftPressed -> { onPrevious(); true }
                                    event.key == Key.Enter -> { onNext(); true }
                                    else -> false
                                }
                            },
                    )
                    if (query.isEmpty()) {
                        Text(
                            "Search terminal…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            MachineText(
                if (query.isEmpty()) "" else if (matchCount == 0) "0/0" else "${activeIndex + 1}/$matchCount",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconAction(Icons.Outlined.KeyboardArrowUp, "Previous match", onPrevious, enabled = matchCount > 0, size = 26.dp)
            IconAction(Icons.Outlined.KeyboardArrowDown, "Next match", onNext, enabled = matchCount > 0, size = 26.dp)
            IconAction(Icons.Outlined.Close, "Close search (Esc)", onClose, size = 26.dp)
        }
    }
}

// ---- 2. Scrollback Jump-to-Bottom Pill ----------------------------------------------------------

@Composable
fun DesktopScrollbackJumpPill(
    linesBack: Int,
    onJumpToBottom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onJumpToBottom,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                Icons.Outlined.ArrowDownward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                "$linesBack lines · Bottom",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ---- 3. Link Action Dialog ----------------------------------------------------------------------

@Composable
fun DesktopLinkActionDialog(
    link: TerminalLink,
    callbackInfo: LocalhostCallbackInfo?,
    isPortAlreadyTunneled: Boolean,
    tailscaleTarget: TailscaleWebTarget?,
    canTunnel: Boolean,
    onOpenBrowser: () -> Unit,
    onTunnelAndOpen: (() -> Unit)?,
    onTailscalePreviewAndOpen: (() -> Unit)?,
    onEditRemotePath: (() -> Unit)?,
    onAskAgent: (() -> Unit)?,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (link.type == LinkType.PATH) "Remote file path" else "Link actions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MachineText(
                        link.text,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (tailscaleTarget != null && onTailscalePreviewAndOpen != null) {
                        Button(onClick = onTailscalePreviewAndOpen) {
                            Icon(Icons.Outlined.Hub, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Tailscale preview")
                        }
                    }
                    if (callbackInfo != null && canTunnel && onTunnelAndOpen != null) {
                        Button(onClick = onTunnelAndOpen) {
                            Icon(Icons.Outlined.VpnKey, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(if (isPortAlreadyTunneled) "Open tunneled :${callbackInfo.port}" else "Tunnel :${callbackInfo.port} & Open")
                        }
                    }
                    if (link.type != LinkType.PATH) {
                        OutlinedButton(onClick = onOpenBrowser) {
                            Icon(Icons.Outlined.OpenInBrowser, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Open in browser")
                        }
                    }
                    if (link.type == LinkType.PATH && onEditRemotePath != null) {
                        Button(onClick = onEditRemotePath) {
                            Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Edit file")
                        }
                    }
                    if (link.type == LinkType.PATH && onAskAgent != null) {
                        OutlinedButton(onClick = onAskAgent) {
                            Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Ask agent")
                        }
                    }
                    OutlinedButton(onClick = onCopy) {
                        Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Copy")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

// ---- 4. Links in Session Dialog -----------------------------------------------------------------

private enum class DesktopLinksFilter(val label: String) { ALL("All"), WEB("Web"), FILES("Files"), OTHER("Other") }

@Composable
fun DesktopSessionLinksDialog(
    links: List<TerminalLink>,
    activeEphemeralPorts: Set<Int>,
    tailscaleForwards: List<BackendForward>,
    canTunnel: Boolean,
    resolveTailscaleTarget: ((String) -> TailscaleWebTarget?)?,
    onOpen: (TerminalLink) -> Unit,
    onTunnelAndOpen: (TerminalLink, Int) -> Unit,
    onStopTunnel: (Int) -> Unit,
    onTailscalePreviewAndOpen: ((TerminalLink, TailscaleWebTarget) -> Unit)?,
    onStopTailscaleForward: ((Int) -> Unit)?,
    onEditRemoteFile: ((String) -> Unit)?,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val grouped = remember(links) { groupSessionLinks(links) }
    var filter by remember { mutableStateOf(DesktopLinksFilter.ALL) }

    val displayed = when (filter) {
        DesktopLinksFilter.ALL -> links
        DesktopLinksFilter.WEB -> grouped.web
        DesktopLinksFilter.FILES -> grouped.files
        DesktopLinksFilter.OTHER -> grouped.other
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Links in session (${links.size})") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (activeEphemeralPorts.isNotEmpty()) {
                    Text("Active OAuth Tunnels", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeEphemeralPorts.sorted().forEach { port ->
                            ActionTrayChip(
                                label = "localhost:$port · Stop",
                                selected = true,
                                onClick = { onStopTunnel(port) },
                                icon = Icons.Outlined.Close,
                            )
                        }
                    }
                }
                if (tailscaleForwards.isNotEmpty() && onStopTailscaleForward != null) {
                    Text("Active Tailnet Previews", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tailscaleForwards.forEach { fwd ->
                            ActionTrayChip(
                                label = "${fwd.targetHost}:${fwd.targetPort} · Stop",
                                selected = true,
                                onClick = { onStopTailscaleForward(fwd.localPort) },
                                icon = Icons.Outlined.Close,
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DesktopLinksFilter.entries.forEach { candidate ->
                        FilterChip(
                            selected = filter == candidate,
                            onClick = { filter = candidate },
                            label = { Text(candidate.label) },
                        )
                    }
                }
                if (displayed.isEmpty()) {
                    Text(
                        "No links detected in this session yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(displayed, key = { "${it.row}|${it.startCol}|${it.text}" }) { link ->
                            val callback = if (link.type == LinkType.URL) detectLocalhostCallback(link.text) else null
                            val tsTarget = if (link.type == LinkType.URL) resolveTailscaleTarget?.invoke(link.text) else null
                            val filePath = if (link.type == LinkType.URL) extractFileUriPath(link.text) else null

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        linkDisplayTitle(link),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MachineText(
                                        link.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (tsTarget != null && onTailscalePreviewAndOpen != null) {
                                            Button(
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                onClick = { onTailscalePreviewAndOpen(link, tsTarget) },
                                            ) { Text("Tailscale preview", style = MaterialTheme.typography.labelSmall) }
                                        }
                                        if (callback != null && canTunnel) {
                                            Button(
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                onClick = { onTunnelAndOpen(link, callback.port) },
                                            ) { Text("Tunnel :${callback.port} & Open", style = MaterialTheme.typography.labelSmall) }
                                        }
                                        if (filePath != null && onEditRemoteFile != null) {
                                            OutlinedButton(
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                onClick = { onEditRemoteFile(filePath) },
                                            ) { Text("Edit file", style = MaterialTheme.typography.labelSmall) }
                                        }
                                        OutlinedButton(
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = { onOpen(link) },
                                        ) { Text("Open", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = { onCopy(link.text) },
                                        ) { Text("Copy", style = MaterialTheme.typography.labelSmall) }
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

// ---- 5. Listening Ports Dialog ------------------------------------------------------------------

@Composable
fun DesktopListeningPortsDialog(
    activeEphemeralPorts: Set<Int>,
    onRefreshPorts: suspend () -> Result<List<RemoteListeningPort>>,
    onForwardAndOpen: (Int) -> Unit,
    onForwardOnly: (Int) -> Unit,
    onOpenForwarded: (Int) -> Unit,
    onStopForward: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var refreshTick by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var ports by remember { mutableStateOf<List<RemoteListeningPort>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick) {
        loading = true
        error = null
        onRefreshPorts().fold(
            onSuccess = { ports = it },
            onFailure = { error = it.message ?: "Failed to scan listening ports" },
        )
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Listening ports", modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.Refresh, "Refresh ports", { refreshTick++ }, size = 28.dp)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeEphemeralPorts.isNotEmpty()) {
                    Text("Active Forwards", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeEphemeralPorts.sorted().forEach { port ->
                            ActionTrayChip(
                                label = ":$port · Open",
                                selected = true,
                                onClick = { onOpenForwarded(port) },
                                icon = Icons.Outlined.OpenInBrowser,
                            )
                            ActionTrayChip(
                                label = "Stop :$port",
                                onClick = { onStopForward(port) },
                                icon = Icons.Outlined.Close,
                            )
                        }
                    }
                    HorizontalDivider()
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                    ports.isEmpty() -> Text(
                        "No unprivileged listening TCP ports found (1024–65535).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(ports, key = { it.port }) { entry ->
                            val forwarded = entry.port in activeEphemeralPorts
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        MachineText(
                                            ":${entry.port}  ${entry.processName ?: "unknown"}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        )
                                        MachineText(
                                            buildString {
                                                append(entry.bindAddress)
                                                entry.pid?.let { append(" · pid $it") }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (forwarded) {
                                        Button(
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = { onOpenForwarded(entry.port) },
                                        ) { Text("Open", style = MaterialTheme.typography.labelSmall) }
                                    } else {
                                        OutlinedButton(
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            onClick = { onForwardOnly(entry.port) },
                                        ) { Text("Fwd", style = MaterialTheme.typography.labelSmall) }
                                        Button(
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = { onForwardAndOpen(entry.port) },
                                        ) { Text("Open", style = MaterialTheme.typography.labelSmall) }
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

// ---- 6. tmux Inspector Dialog -------------------------------------------------------------------

@Composable
fun DesktopTmuxInspectorDialog(
    onRefresh: suspend () -> RemoteTmuxInspectResult,
    onSelectWindow: suspend (sessionName: String, windowIndex: Int) -> Unit,
    onSelectPane: suspend (sessionName: String, windowIndex: Int, paneIndex: Int) -> Unit,
    onNewWindow: suspend (sessionName: String) -> Unit,
    onKillWindow: suspend (sessionName: String, windowIndex: Int) -> Unit,
    onSwitchOrAttachSession: suspend (sessionName: String) -> Unit,
    onNewSession: suspend (sessionName: String) -> Unit,
    onKillSession: suspend (sessionName: String) -> Unit,
    onDismiss: () -> Unit,
    currentTmuxSessionName: String? = null,
    onOpenInNewTab: ((sessionName: String) -> Unit)? = null,
    onCreateAndOpenInNewTab: (suspend (sessionName: String) -> Unit)? = null,
    onStartDefaultSession: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<RemoteTmuxInspectResult?>(null) }
    var newSessionName by remember { mutableStateOf("") }
    val newSessionNameError = validateTmuxSessionName(newSessionName)
    val validNewSessionName = newSessionName.isNotBlank() && newSessionNameError == null
    val defaultSessionName = resolveTmuxSessionName(currentTmuxSessionName)

    LaunchedEffect(refreshTick) {
        result = null
        result = onRefresh()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("tmux Inspector", modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.Refresh, "Refresh tmux", { refreshTick++ }, size = 28.dp)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DesktopTextField(
                        value = newSessionName,
                        onValueChange = { newSessionName = it },
                        label = "New session",
                        placeholder = "work",
                        isError = newSessionNameError != null,
                        supportingText = newSessionNameError,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = validNewSessionName,
                        onClick = {
                            val name = newSessionName.trim()
                            newSessionName = ""
                            scope.launch {
                                onNewSession(name)
                                refreshTick++
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Create")
                    }
                    if (onCreateAndOpenInNewTab != null) {
                        OutlinedButton(
                            enabled = validNewSessionName,
                            onClick = {
                                val name = newSessionName.trim()
                                newSessionName = ""
                                scope.launch {
                                    onCreateAndOpenInNewTab(name)
                                    onDismiss()
                                }
                            },
                        ) {
                            Text("Create & open")
                        }
                    }
                }
                HorizontalDivider()
                when (val current = result) {
                    null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                    RemoteTmuxInspectResult.NotInstalled -> Text(
                        "tmux is not installed on this host.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RemoteTmuxInspectResult.NoServer -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "No active tmux server running. Create a session above to start one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (onStartDefaultSession != null) {
                            OutlinedButton(
                                onClick = {
                                    onStartDefaultSession()
                                    onDismiss()
                                },
                            ) {
                                Text("Start & attach $defaultSessionName")
                            }
                        }
                    }
                    is RemoteTmuxInspectResult.Error -> Text(
                        current.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    is RemoteTmuxInspectResult.Available -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(current.sessions, key = { it.name }) { session ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            session.name,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (session.attached) {
                                            Text(
                                                "attached",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = StatusColors.ok(),
                                            )
                                        }
                                        ActionTrayChip(
                                            label = "Attach",
                                            onClick = {
                                                scope.launch { onSwitchOrAttachSession(session.name) }
                                                onDismiss()
                                            },
                                        )
                                        if (onOpenInNewTab != null) {
                                            ActionTrayChip(
                                                label = "New tab",
                                                onClick = {
                                                    onOpenInNewTab(session.name)
                                                    onDismiss()
                                                },
                                            )
                                        }
                                        IconAction(
                                            Icons.Outlined.Add,
                                            "New window in ${session.name}",
                                            onClick = {
                                                scope.launch {
                                                    onNewWindow(session.name)
                                                    refreshTick++
                                                }
                                            },
                                            size = 24.dp,
                                        )
                                        IconAction(
                                            Icons.Outlined.Delete,
                                            "Kill session ${session.name}",
                                            onClick = {
                                                scope.launch {
                                                    onKillSession(session.name)
                                                    refreshTick++
                                                }
                                            },
                                            tint = MaterialTheme.colorScheme.error,
                                            size = 24.dp,
                                        )
                                    }
                                    session.windows.forEach { win: RemoteTmuxWindow ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    scope.launch {
                                                        onSelectWindow(session.name, win.index)
                                                        refreshTick++
                                                    }
                                                }
                                                .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                MachineText(
                                                    "${win.index}: ${win.name}" +
                                                        (if (win.active) " *" else "") +
                                                        (if (win.bellFlag) " !" else ""),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (win.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                IconAction(
                                                    Icons.Outlined.Close,
                                                    "Kill window ${win.index}",
                                                    onClick = {
                                                        scope.launch {
                                                            onKillWindow(session.name, win.index)
                                                            refreshTick++
                                                        }
                                                    },
                                                    size = 22.dp,
                                                )
                                            }
                                            win.panes.forEach { pane ->
                                                MachineText(
                                                    "  pane ${pane.paneIndex}: ${pane.currentCommand}  ${pane.currentPath}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            scope.launch {
                                                                onSelectPane(session.name, win.index, pane.paneIndex)
                                                                refreshTick++
                                                            }
                                                        },
                                                )
                                            }
                                        }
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

// ---- 7. Git Diff Dialog -------------------------------------------------------------------------

@Composable
fun DesktopGitDiffDialog(
    onRefresh: suspend (dirOverride: String?) -> RemoteGitRepoSnapshot,
    onEditFile: (absolutePath: String) -> Unit,
    onAskAgent: (prompt: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var dirOverride by remember { mutableStateOf("") }
    var refreshTick by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf<RemoteGitRepoSnapshot?>(null) }
    var expandedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(refreshTick) {
        loading = true
        val res = onRefresh(dirOverride.trim().ifBlank { null })
        snapshot = res
        if (expandedPaths.isEmpty() && res.files.size == 1) {
            expandedPaths = setOf(res.files.first().path)
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Git diff", modifier = Modifier.weight(1f))
                snapshot?.branch?.takeIf { it.isNotBlank() }?.let { branch ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    ) {
                        MachineText(
                            branch,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                IconAction(Icons.Outlined.Refresh, "Refresh git diff", { refreshTick++ }, size = 28.dp)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DesktopTextField(
                        value = dirOverride,
                        onValueChange = { dirOverride = it },
                        label = "Directory override (blank = active pane cwd)",
                        placeholder = "~/project",
                        onSubmit = { refreshTick++ },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { refreshTick++ }) { Text("Scan") }
                }
                val current = snapshot
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                    current == null -> Unit
                    current.error != null -> Text(
                        current.error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> {
                        MachineText(
                            current.repoRoot,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (current.files.isEmpty()) {
                            Text(
                                "Working tree clean.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusColors.ok(),
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(current.files, key = { it.path }) { file ->
                                    val expanded = file.path in expandedPaths
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        expandedPaths = if (expanded) expandedPaths - file.path else expandedPaths + file.path
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                MachineText(
                                                    file.status,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = when {
                                                        file.status.contains("D") -> MaterialTheme.colorScheme.error
                                                        file.status.contains("A") || file.status == "??" -> StatusColors.ok()
                                                        else -> MaterialTheme.colorScheme.primary
                                                    },
                                                )
                                                Text(
                                                    file.path,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Icon(
                                                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            AnimatedVisibility(visible = expanded) {
                                                Column(
                                                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                                                    ) {
                                                        Column(
                                                            Modifier
                                                                .fillMaxWidth()
                                                                .verticalScroll(rememberScrollState())
                                                                .horizontalScroll(rememberScrollState())
                                                                .padding(8.dp),
                                                        ) {
                                                            file.diffHunk.lines().forEach { diffLine ->
                                                                val lineColor = when {
                                                                    diffLine.startsWith("+") && !diffLine.startsWith("+++") -> Color(0xFF81C784)
                                                                    diffLine.startsWith("-") && !diffLine.startsWith("---") -> Color(0xFFE57373)
                                                                    diffLine.startsWith("@@") -> Color(0xFF64B5F6)
                                                                    else -> MaterialTheme.colorScheme.onSurface
                                                                }
                                                                Text(
                                                                    diffLine,
                                                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = ChromeMonoFontFamily),
                                                                    color = lineColor,
                                                                    softWrap = false,
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        OutlinedButton(
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                            onClick = {
                                                                val abs = current.repoRoot.trimEnd('/') + "/" + file.path.trimStart('/')
                                                                onEditFile(abs)
                                                            },
                                                        ) { Text("Edit file", style = MaterialTheme.typography.labelSmall) }
                                                        OutlinedButton(
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                            onClick = {
                                                                onAskAgent("Review the changes in ${file.path} and check for any bugs or improvements.")
                                                            },
                                                        ) { Text("Ask agent", style = MaterialTheme.typography.labelSmall) }
                                                    }
                                                }
                                            }
                                        }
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
