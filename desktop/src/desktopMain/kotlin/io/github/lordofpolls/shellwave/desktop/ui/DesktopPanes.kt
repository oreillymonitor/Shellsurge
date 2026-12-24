@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.github.lordofpolls.shellwave.core.SHELLSURGE_RELEASES_URL
import io.github.lordofpolls.shellwave.core.SHELLSURGE_REPO_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_ATTRIBUTION
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_FDROID_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_PLAY_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_REPO_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_SPONSORS_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_SUPPORT_NOTE
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget
import io.github.lordofpolls.shellwave.feature.home.parseQuickConnect
import io.github.lordofpolls.shellwave.ui.design.ChromeMonoFontFamily
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import io.github.lordofpolls.shellwave.feature.scripts.ScriptMode
import io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplate
import io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplates
import io.github.lordofpolls.shellwave.feature.scripts.label
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.GroupEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.core.prefs.ThemeMode
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.EmptyState
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.Wordmark
import io.github.lordofpolls.shellwave.ui.design.ok
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii

// ---- Hosts ----------------------------------------------------------------------------------

/**
 * Hosts destination: wordmark header, dense search, then group headers and [DesktopHostCard]s in
 * one lazy list (so a long host list virtualises instead of composing every card).
 *
 * Callback-for-callback this replaces `HostListPane`; the host/group filtering and grouping rules
 * are the same. Group collapse is per-run UI state (the desktop has no group editor yet, so
 * persisting `GroupEntity.collapsed` would have no way to be undone from the UI).
 */
@Composable
fun HostsPane(
    hosts: List<HostEntity>,
    groups: List<GroupEntity>,
    sessionsByHost: Map<Long, DesktopSshSession>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onConnect: (HostEntity) -> Unit,
    onEdit: (HostEntity) -> Unit,
    onDeleteRequest: (HostEntity) -> Unit,
    onScripts: (HostEntity) -> Unit,
    onTunnels: (HostEntity) -> Unit,
    onAddHost: () -> Unit,
    onImportSshConfig: () -> Unit,
    modifier: Modifier = Modifier,
    tailscaleConnected: Boolean = false,
    onOpenTailnetPeers: (() -> Unit)? = null,
    showHeader: Boolean = true,
    onQuickConnect: ((QuickConnectTarget) -> Unit)? = null,
    onDuplicate: ((HostEntity) -> Unit)? = null,
    onOpenNewTab: ((HostEntity) -> Unit)? = null,
) {
    val filtered = remember(hosts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) hosts else hosts.filter {
            (it.label ?: "").lowercase().contains(q) ||
                it.hostname.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }
    val byGroup = remember(filtered) { filtered.groupBy { it.groupId } }
    val orderedGroups = remember(groups, byGroup) {
        groups.mapNotNull { g -> byGroup[g.id]?.takeIf { it.isNotEmpty() }?.let { g to it } }
    }
    val ungrouped = byGroup[null].orEmpty()
    var collapsed by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var quickConnectText by rememberSaveable { mutableStateOf("") }
    val searching = searchQuery.isNotBlank()

    Column(modifier.fillMaxSize()) {
        if (showHeader) {
            PaneHeader(
                title = { Wordmark() },
                actions = {
                    if (onOpenTailnetPeers != null) {
                        IconAction(
                            Icons.Outlined.Hub,
                            if (tailscaleConnected) "Tailnet Devices (connected)" else "Tailnet Devices",
                            onOpenTailnetPeers,
                            tint = if (tailscaleConnected) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    IconAction(Icons.Outlined.FileOpen, "Import from ~/.ssh/config", onImportSshConfig)
                    IconAction(Icons.Outlined.Add, "Add host (Ctrl+Shift+T)", onAddHost)
                },
            )
        }
        Box(Modifier.padding(start = 12.dp, end = 12.dp, top = if (showHeader) 0.dp else 10.dp)) {
            SearchField(searchQuery, onSearchChange, placeholder = "Search hosts")
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onQuickConnect != null) {
                item(key = "quickConnect") {
                    DesktopQuickConnectRow(
                        text = quickConnectText,
                        onTextChange = { quickConnectText = it },
                        onConnect = { target ->
                            onQuickConnect(target)
                        },
                    )
                }
            }
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    if (hosts.isEmpty()) {
                        EmptyState("No saved hosts yet.", actionLabel = "Add host", onAction = onAddHost)
                    } else {
                        EmptyState("No hosts match \"$searchQuery\".")
                    }
                }
            }
            orderedGroups.forEach { (group, groupHosts) ->
                val isCollapsed = group.id in collapsed && !searching
                item(key = "group-${group.id}") {
                    DesktopGroupHeader(
                        name = group.name,
                        accent = Color(group.color),
                        count = groupHosts.size,
                        collapsed = isCollapsed,
                        onToggle = { collapsed = if (group.id in collapsed) collapsed - group.id else collapsed + group.id },
                    )
                }
                if (!isCollapsed) {
                    items(groupHosts, key = { "host-${it.id}" }) { host ->
                        HostCardItem(host, Color(group.color), sessionsByHost, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels, onDuplicate, onOpenNewTab)
                    }
                }
            }
            if (ungrouped.isNotEmpty()) {
                if (orderedGroups.isNotEmpty()) {
                    item(key = "ungrouped") {
                        Text(
                            "Ungrouped",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 28.dp, top = 8.dp),
                        )
                    }
                }
                items(ungrouped, key = { "host-${it.id}" }) { host ->
                    HostCardItem(host, null, sessionsByHost, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels, onDuplicate, onOpenNewTab)
                }
            }
        }
    }
}

@Composable
private fun DesktopQuickConnectRow(
    text: String,
    onTextChange: (String) -> Unit,
    onConnect: (QuickConnectTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val target = parseQuickConnect(text)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(DesktopRadii.chip),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DesktopDims.controlHeight)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) {
                    MachineText(
                        "user@host:port",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = ChromeMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                !event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed &&
                                target != null
                            ) {
                                onConnect(target)
                                true
                            } else {
                                false
                            }
                        },
                )
            }
        }
        FilledTonalButton(
            onClick = { target?.let(onConnect) },
            enabled = target != null,
            shape = RoundedCornerShape(DesktopRadii.chip),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.height(DesktopDims.controlHeight),
        ) {
            Text("Connect", maxLines = 1)
        }
    }
}

@Composable
private fun HostCardItem(
    host: HostEntity,
    groupAccent: Color?,
    sessionsByHost: Map<Long, DesktopSshSession>,
    onConnect: (HostEntity) -> Unit,
    onEdit: (HostEntity) -> Unit,
    onDelete: (HostEntity) -> Unit,
    onScripts: (HostEntity) -> Unit,
    onTunnels: (HostEntity) -> Unit,
    onDuplicate: ((HostEntity) -> Unit)? = null,
    onOpenNewTab: ((HostEntity) -> Unit)? = null,
) {
    DesktopHostCard(
        host = host,
        accent = host.color?.let { Color(it) } ?: groupAccent,
        session = sessionsByHost[host.id],
        onConnect = { onConnect(host) },
        onEdit = { onEdit(host) },
        onDelete = { onDelete(host) },
        onScripts = { onScripts(host) },
        onTunnels = { onTunnels(host) },
        onDuplicate = onDuplicate?.let { cb -> { cb(host) } },
        onOpenNewTab = onOpenNewTab?.let { cb -> { cb(host) } },
    )
}

/** Colour dot, name, count and a collapse chevron (Android `GroupHeader`, minus the edit menu). */
@Composable
private fun DesktopGroupHeader(
    name: String,
    accent: Color,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(DesktopRadii.chip)).clickable(onClick = onToggle)
            .padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            count.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
            contentDescription = if (collapsed) "Expand $name" else "Collapse $name",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---- Sessions -------------------------------------------------------------------------------

/** Sessions destination: every open tab with its live status; click selects, X closes. */
@Composable
fun SessionsPane(
    tabs: List<StripTab>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    Column(modifier.fillMaxSize()) {
        if (showHeader) {
            PaneHeader(title = { PaneTitle("Sessions") })
        }
        if (tabs.isEmpty()) {
            EmptyState("No open sessions. Connect to a host from the Hosts tab.")
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val status by tab.session.status.collectAsState()
                    Card(onClick = { onSelect(tab.id) }, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    tab.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (tab.id == selectedId) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                                tab.tmuxBadge?.takeIf { it.isNotBlank() }?.let { badge ->
                                    androidx.compose.material3.Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        MachineText(
                                            "tmux: $badge",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                SessionStatusMarker(status)
                            }
                            IconAction(Icons.Outlined.Close, "Close session", { onClose(tab.id) })
                        }
                    }
                }
            }
        }
    }
}

// ---- Scripts --------------------------------------------------------------------------------

/**
 * Scripts destination: every saved script with its mode and target host. Opening a script that
 * targets a host launches the existing per-host scripts dialog; host-agnostic scripts run from a
 * host card's tray (they run against that card's host), so they are listed but not clickable.
 */
enum class DesktopScriptsTab { SAVED, TEMPLATES }

/**
 * Scripts destination organized into two inline tabs (`My scripts` and `Templates`), matching
 * Android's `ScriptsScreen` so built-in starter templates are directly browsable and usable.
 */
@Composable
fun ScriptsPane(
    scripts: List<ScriptEntity>,
    hosts: List<HostEntity>,
    onOpenForHost: (HostEntity) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    onAddScript: (() -> Unit)? = null,
    onAddFromTemplate: ((ScriptTemplate) -> Unit)? = null,
    onRunScript: ((ScriptEntity) -> Unit)? = null,
    onEditScript: ((ScriptEntity) -> Unit)? = null,
    onDeleteScript: ((ScriptEntity) -> Unit)? = null,
) {
    val hostById = remember(hosts) { hosts.associateBy { it.id } }
    var activeTab by rememberSaveable { mutableStateOf(DesktopScriptsTab.SAVED) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(modifier.fillMaxSize()) {
        if (showHeader) {
            PaneHeader(
                title = { PaneTitle("Scripts") },
                actions = {
                    if (onAddScript != null) {
                        IconAction(
                            icon = Icons.Outlined.Add,
                            description = "Add script",
                            onClick = onAddScript,
                        )
                    }
                },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionTrayChip(
                label = "My scripts (${scripts.size})",
                selected = activeTab == DesktopScriptsTab.SAVED,
                onClick = { activeTab = DesktopScriptsTab.SAVED },
            )
            ActionTrayChip(
                label = "Templates (${ScriptTemplates.ALL.size})",
                selected = activeTab == DesktopScriptsTab.TEMPLATES,
                onClick = { activeTab = DesktopScriptsTab.TEMPLATES },
            )
            if (!showHeader && onAddScript != null) {
                Spacer(Modifier.weight(1f))
                ActionTrayChip(
                    label = "New",
                    onClick = onAddScript,
                    icon = Icons.Outlined.Add,
                )
            }
        }

        when (activeTab) {
            DesktopScriptsTab.SAVED -> {
                if (scripts.isEmpty()) {
                    EmptyState(
                        message = "No scripts yet.",
                        actionLabel = "Browse templates",
                        onAction = { activeTab = DesktopScriptsTab.TEMPLATES },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(scripts, key = { it.id }) { script ->
                            val target = script.targetHostId?.let { hostById[it] }
                            val decodedMode = runCatching { ScriptMode.valueOf(script.mode) }.getOrNull()
                            val modeLabel = decodedMode?.label()?.uppercase() ?: script.mode
                            val targetLabel = target?.let { it.label ?: it.hostname }
                                ?: "Ask each run".takeIf {
                                    script.targetHostId == null &&
                                        decodedMode != null &&
                                        decodedMode != ScriptMode.SEND_TO_CURRENT
                                }
                            val meta = if (targetLabel == null) modeLabel else "$modeLabel · $targetLabel"
                            val runAction: (() -> Unit)? = when {
                                onRunScript != null -> ({ onRunScript(script) })
                                target != null -> ({ onOpenForHost(target) })
                                else -> null
                            }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        script.color?.let { argb ->
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(argb)),
                                            )
                                        }
                                        Text(
                                            script.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    MachineText(
                                        meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MachineText(
                                        script.snippet.lineSequence().firstOrNull().orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (runAction != null || onEditScript != null || onDeleteScript != null) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(top = 4.dp),
                                        ) {
                                            if (runAction != null) {
                                                ActionTrayChip(
                                                    label = "Run",
                                                    onClick = runAction,
                                                    icon = Icons.Outlined.PlayArrow,
                                                )
                                            }
                                            if (onEditScript != null) {
                                                IconAction(
                                                    icon = Icons.Outlined.Edit,
                                                    description = "Edit script",
                                                    onClick = { onEditScript(script) },
                                                )
                                            }
                                            if (onDeleteScript != null) {
                                                IconAction(
                                                    icon = Icons.Outlined.Delete,
                                                    description = "Delete script",
                                                    onClick = { pendingDeleteId = script.id },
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

            DesktopScriptsTab.TEMPLATES -> {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ScriptTemplates.ALL, key = { it.name }) { template ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = template.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = template.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { onAddFromTemplate?.invoke(template) },
                                    ) {
                                        Text("Use")
                                    }
                                }
                                MachineText(
                                    text = template.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    scripts.firstOrNull { it.id == pendingDeleteId }?.let { script ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Delete script?") },
            text = { Text("Removes \"${script.name}\" and its run history. Can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteScript?.invoke(script)
                    pendingDeleteId = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("Cancel") }
            },
        )
    }
}

// ---- Keys -----------------------------------------------------------------------------------

/** Keys destination: stored credentials, read-only for now (add/import/delete is Step 6). */
@Composable
fun KeysPane(
    credentials: List<CredentialEntity>,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    Column(modifier.fillMaxSize()) {
        if (showHeader) {
            PaneHeader(title = { PaneTitle("Keys") })
        }
        if (credentials.isEmpty()) {
            EmptyState("No stored credentials yet. Save a host with a password or key to add one.")
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(credentials, key = { it.id }) { credential ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    credential.label ?: "(unnamed)",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                MachineText(
                                    credential.type.lowercase().replace('_', ' '),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            credential.publicKeyText?.takeIf { it.isNotBlank() }?.let {
                                MachineText(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- Settings -------------------------------------------------------------------------------

private fun ColourTheme.displayLabel(): String = when (this) {
    ColourTheme.DYNAMIC -> "System Accent"
    ColourTheme.SCHEMATIC -> "Schematic"
    ColourTheme.NOTHING -> "Nothing"
    ColourTheme.AMBER -> "Amber"
    ColourTheme.PHOSPHOR -> "Phosphor"
}

private fun ThemeMode.displayLabel(): String = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

/**
 * Orderly, searchable, collapsible Settings destination matching Android's `SettingsScreen` card
 * layout. Only Appearance starts expanded; searching auto-expands every matching card.
 */
@Composable
fun SettingsPane(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    colourTheme: ColourTheme,
    onColourTheme: (ColourTheme) -> Unit,
    vaultUnlocked: Boolean,
    vaultIdleMinutes: Int,
    onLockVault: () -> Unit,
    onVaultIdleMinutesChange: (Int) -> Unit,
    tailnet: @Composable () -> Unit,
    ai: @Composable () -> Unit,
    terminal: @Composable () -> Unit = {},
    notifications: @Composable () -> Unit = {},
    codingAgents: @Composable () -> Unit = {},
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
    onShowShortcuts: () -> Unit,
    onShowAbout: () -> Unit,
    modifier: Modifier = Modifier,
    tailnetSummary: String = "Userspace tsnet",
    tailnetBadge: String? = null,
    tailnetBadgeOk: Boolean = false,
    terminalSummary: String = "Font, cursor, quick bar & voice",
    notificationsSummary: String = "Alerts on · Bell: Flash",
    notificationsBadge: String? = null,
    notificationsBadgeOk: Boolean = false,
    codingAgentsSummary: String = "CLI harnesses & default deck",
    aiSummary: String = "Prompt refinement & shell commands",
    showHeader: Boolean = true,
    integratedHeaderBar: Boolean = true,
    onIntegratedHeaderBarChange: ((Boolean) -> Unit)? = null,
    uiScaleOption: String = "AUTO",
    onUiScaleOptionChange: ((String) -> Unit)? = null,
    vaultUseSystemKeyring: Boolean = true,
    onVaultUseSystemKeyringChange: ((Boolean) -> Unit)? = null,
    vaultUsingSystemKeyring: Boolean = false,
    vaultSystemKeyringAvailable: Boolean = false,
    vaultPromptOnStartup: Boolean = false,
    onVaultPromptOnStartupChange: ((Boolean) -> Unit)? = null,
    onUnlockVault: (() -> Unit)? = null,
    defaultResilientSession: Boolean = true,
    onDefaultResilientSessionChange: ((Boolean) -> Unit)? = null,
    onOpenKnownHosts: (() -> Unit)? = null,
    systemAccentColorArgb: Int? = null,
    appVersion: String = "",
    onOpenUrl: ((String) -> Unit)? = null,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedSectionNames by rememberSaveable {
        mutableStateOf(listOf(DesktopSettingsSection.APPEARANCE.name))
    }
    val matchedSections = remember(searchQuery) { matchingDesktopSettingsSections(searchQuery) }
    val isSearching = searchQuery.isNotBlank()
    fun isExpanded(section: DesktopSettingsSection): Boolean =
        isSearching || section.name in expandedSectionNames
    fun toggleHandler(section: DesktopSettingsSection): (() -> Unit)? =
        if (isSearching) null else {
            {
                expandedSectionNames = if (section.name in expandedSectionNames) {
                    expandedSectionNames - section.name
                } else {
                    expandedSectionNames + section.name
                }
            }
        }

    Column(modifier.fillMaxSize()) {
        if (showHeader) {
            PaneHeader(title = { PaneTitle("Settings") })
        }
        Box(Modifier.padding(start = 12.dp, end = 12.dp, top = if (showHeader) 0.dp else 10.dp, bottom = 10.dp)) {
            SearchField(searchQuery, { searchQuery = it }, placeholder = "Search settings…")
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (matchedSections.isEmpty()) {
                DesktopSettingsCard(
                    title = "No matches",
                    icon = Icons.Outlined.Info,
                ) {
                    Text(
                        "No settings match \"$searchQuery\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { searchQuery = "" }) {
                        Text("Clear search")
                    }
                }
            }

            // 1. Appearance
            if (DesktopSettingsSection.APPEARANCE in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.APPEARANCE.title,
                    icon = Icons.Outlined.Palette,
                    summary = "${themeMode.displayLabel()} · ${colourTheme.displayLabel()}",
                    expanded = isExpanded(DesktopSettingsSection.APPEARANCE),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.APPEARANCE),
                ) {
                    DesktopSettingsSegmentedGroup(
                        label = "Theme mode",
                        options = ThemeMode.entries,
                        selected = themeMode,
                        labelOf = { it.displayLabel() },
                        onSelect = onThemeMode,
                    )
                    DesktopColourPaletteSelector(
                        selected = colourTheme,
                        onSelect = onColourTheme,
                        systemAccentColorArgb = systemAccentColorArgb,
                    )
                    if (onIntegratedHeaderBarChange != null) {
                        DesktopSettingsDivider()
                        DesktopSettingsSwitch(
                            title = "Integrated headerbar",
                            description = "GNOME-style unified titlebar with tabs and window controls.",
                            checked = integratedHeaderBar,
                            onCheckedChange = onIntegratedHeaderBarChange,
                        )
                    }
                    if (onUiScaleOptionChange != null) {
                        DesktopSettingsDivider()
                        Text(
                            "UI scale",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "AUTO" to "Auto",
                                "1.0" to "100%",
                                "1.25" to "125%",
                                "1.5" to "150%",
                                "1.75" to "175%",
                                "2.0" to "200%",
                            ).forEach { (value, label) ->
                                ActionTrayChip(
                                    label = label,
                                    selected = uiScaleOption == value,
                                    onClick = { onUiScaleOptionChange(value) },
                                )
                            }
                        }
                        Text(
                            "Takes effect on next launch; enable xwayland-native-scaling on GNOME Wayland for sharp fractional scaling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 2. Terminal & Input
            if (DesktopSettingsSection.TERMINAL in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.TERMINAL.title,
                    icon = Icons.Outlined.Terminal,
                    summary = terminalSummary,
                    expanded = isExpanded(DesktopSettingsSection.TERMINAL),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.TERMINAL),
                ) {
                    terminal()
                }
            }

            // 3. Notifications
            if (DesktopSettingsSection.NOTIFICATIONS in matchedSections) {
                val expanded = isExpanded(DesktopSettingsSection.NOTIFICATIONS)
                DesktopSettingsCard(
                    title = DesktopSettingsSection.NOTIFICATIONS.title,
                    icon = Icons.Outlined.Notifications,
                    summary = notificationsSummary,
                    badgeText = if (!expanded) notificationsBadge else null,
                    badgeColor = if (notificationsBadgeOk) StatusColors.ok() else MaterialTheme.colorScheme.onSurfaceVariant,
                    expanded = expanded,
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.NOTIFICATIONS),
                ) {
                    notifications()
                }
            }

            // 4. Coding Agents
            if (DesktopSettingsSection.CODING_AGENTS in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.CODING_AGENTS.title,
                    icon = Icons.Outlined.SmartToy,
                    summary = codingAgentsSummary,
                    expanded = isExpanded(DesktopSettingsSection.CODING_AGENTS),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.CODING_AGENTS),
                ) {
                    codingAgents()
                }
            }

            // 5. AI Assistance
            if (DesktopSettingsSection.AI_ASSISTANCE in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.AI_ASSISTANCE.title,
                    icon = Icons.Outlined.AutoAwesome,
                    summary = aiSummary,
                    expanded = isExpanded(DesktopSettingsSection.AI_ASSISTANCE),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.AI_ASSISTANCE),
                ) {
                    ai()
                }
            }

            // 6. Tailscale
            if (DesktopSettingsSection.TAILSCALE in matchedSections) {
                val expanded = isExpanded(DesktopSettingsSection.TAILSCALE)
                DesktopSettingsCard(
                    title = DesktopSettingsSection.TAILSCALE.title,
                    icon = Icons.Outlined.Hub,
                    summary = tailnetSummary,
                    badgeText = if (!expanded) tailnetBadge else null,
                    badgeColor = if (tailnetBadgeOk) StatusColors.ok() else MaterialTheme.colorScheme.onSurfaceVariant,
                    expanded = expanded,
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.TAILSCALE),
                ) {
                    tailnet()
                }
            }

            // 7. Vault & Security
            if (DesktopSettingsSection.VAULT in matchedSections) {
                val expanded = isExpanded(DesktopSettingsSection.VAULT)
                val vaultBadge = when {
                    vaultUsingSystemKeyring -> "Keyring"
                    vaultUnlocked -> "Unlocked"
                    else -> "Locked"
                }
                val vaultSummary = when {
                    vaultUsingSystemKeyring -> "Auto-unlocked by system keyring"
                    vaultUnlocked -> if (vaultIdleMinutes > 0) "Auto-lock after ${vaultIdleMinutes}m" else "Auto-lock disabled"
                    else -> "Locked (unlocks on demand)"
                }
                DesktopSettingsCard(
                    title = DesktopSettingsSection.VAULT.title,
                    icon = Icons.Outlined.Lock,
                    summary = vaultSummary,
                    badgeText = if (!expanded) vaultBadge else null,
                    badgeColor = if (vaultUsingSystemKeyring || vaultUnlocked) StatusColors.ok() else MaterialTheme.colorScheme.onSurfaceVariant,
                    expanded = expanded,
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.VAULT),
                ) {
                    if (onVaultUseSystemKeyringChange != null) {
                        DesktopSettingsSwitch(
                            title = "Auto-unlock with system keyring",
                            description = when {
                                vaultUsingSystemKeyring -> "Active — credentials are sealed with your desktop login keyring."
                                vaultSystemKeyringAvailable -> "Use GNOME Keyring / Secret Portal instead of a startup passphrase."
                                else -> "No desktop keyring / Secret Portal detected."
                            },
                            checked = vaultUseSystemKeyring,
                            onCheckedChange = onVaultUseSystemKeyringChange,
                        )
                        DesktopSettingsDivider()
                    }
                    if (!vaultUsingSystemKeyring && onVaultPromptOnStartupChange != null) {
                        DesktopSettingsSwitch(
                            title = "Prompt to unlock on startup",
                            description = "When off, ShellSurge only asks when saving or connecting with a sealed credential.",
                            checked = vaultPromptOnStartup,
                            onCheckedChange = onVaultPromptOnStartupChange,
                        )
                        DesktopSettingsDivider()
                    }
                    if (vaultUsingSystemKeyring) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.LockOpen,
                                contentDescription = null,
                                tint = StatusColors.ok(),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                "Unlocked automatically via system keyring.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (vaultUnlocked) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.LockOpen,
                                contentDescription = null,
                                tint = StatusColors.ok(),
                                modifier = Modifier.size(18.dp),
                            )
                            Text("Vault unlocked", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            ActionTrayChip("Lock vault", onLockVault, icon = Icons.Outlined.Lock)
                        }
                        DesktopSettingsDivider()
                        var idleText by remember(vaultIdleMinutes) { mutableStateOf(vaultIdleMinutes.toString()) }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DesktopTextField(
                                value = idleText,
                                onValueChange = { idleText = it.filter { c -> c.isDigit() } },
                                label = "Idle lock (min, 0 = never)",
                                modifier = Modifier.weight(1f),
                            )
                            ActionTrayChip(
                                "Apply",
                                { idleText.toIntOrNull()?.let(onVaultIdleMinutesChange) },
                                enabled = idleText.toIntOrNull() != null,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text("Locked", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            if (onUnlockVault != null) {
                                ActionTrayChip("Unlock vault", onUnlockVault, icon = Icons.Outlined.LockOpen)
                            }
                        }
                    }
                    if (onOpenKnownHosts != null) {
                        DesktopSettingsDivider()
                        DesktopSettingsRow(
                            title = "Trusted host keys",
                            description = "Review fingerprints or remove accepted host keys.",
                            icon = Icons.Outlined.VpnKey,
                            chevron = true,
                            onClick = onOpenKnownHosts,
                        )
                    }
                    if (onDefaultResilientSessionChange != null) {
                        DesktopSettingsDivider()
                        DesktopSettingsSwitch(
                            title = "Resilient session by default",
                            description = "New hosts & quick-connects attach to the shared 'shellsurge' tmux session (same as Android).",
                            checked = defaultResilientSession,
                            onCheckedChange = onDefaultResilientSessionChange,
                        )
                    }
                }
            }

            // 8. Backup & Restore
            if (DesktopSettingsSection.DATA in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.DATA.title,
                    icon = Icons.Outlined.FolderOpen,
                    summary = "Export or import configuration JSON",
                    expanded = isExpanded(DesktopSettingsSection.DATA),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.DATA),
                ) {
                    DesktopSettingsRow(
                        title = "Export config",
                        description = "Save hosts, profiles, schemes & scripts as JSON",
                        icon = Icons.Outlined.Upload,
                        chevron = true,
                        onClick = onExportConfig,
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Import config",
                        description = "Restore from a ShellSurge JSON export",
                        icon = Icons.Outlined.Download,
                        chevron = true,
                        onClick = onImportConfig,
                    )
                }
            }

            // 9. Support Shellwave
            if (DesktopSettingsSection.SUPPORT in matchedSections) {
                DesktopSettingsCard(
                    title = DesktopSettingsSection.SUPPORT.title,
                    icon = Icons.Outlined.FavoriteBorder,
                    summary = "Sponsor the original Shellwave developer",
                    expanded = isExpanded(DesktopSettingsSection.SUPPORT),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.SUPPORT),
                ) {
                    Text(
                        text = "$UPSTREAM_SHELLWAVE_ATTRIBUTION $UPSTREAM_SHELLWAVE_SUPPORT_NOTE",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Sponsor Shellwave on GitHub",
                        description = UPSTREAM_SHELLWAVE_SPONSORS_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(UPSTREAM_SHELLWAVE_SPONSORS_URL) } },
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Shellwave repository",
                        description = UPSTREAM_SHELLWAVE_REPO_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(UPSTREAM_SHELLWAVE_REPO_URL) } },
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Shellwave on Google Play",
                        description = UPSTREAM_SHELLWAVE_PLAY_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(UPSTREAM_SHELLWAVE_PLAY_URL) } },
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Shellwave on F-Droid",
                        description = UPSTREAM_SHELLWAVE_FDROID_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(UPSTREAM_SHELLWAVE_FDROID_URL) } },
                    )
                }
            }

            // 10. Help & About
            if (DesktopSettingsSection.HELP in matchedSections) {
                val versionBadge = appVersion.takeIf { it.isNotBlank() && it != "dev" }?.let { "v$it" }
                DesktopSettingsCard(
                    title = DesktopSettingsSection.HELP.title,
                    icon = Icons.Outlined.Info,
                    summary = "Shortcuts, releases, source & licences",
                    badgeText = versionBadge,
                    badgeColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    expanded = isExpanded(DesktopSettingsSection.HELP),
                    onToggleExpanded = toggleHandler(DesktopSettingsSection.HELP),
                ) {
                    DesktopSettingsRow(
                        title = "Keyboard shortcuts",
                        description = "Terminal chords, quick bar & voice shortcuts",
                        icon = Icons.Outlined.Keyboard,
                        chevron = true,
                        onClick = onShowShortcuts,
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "About ShellSurge & Licences",
                        description = "Built on Shellwave, GPLv3 & third-party notices",
                        icon = Icons.Outlined.Info,
                        badgeText = versionBadge,
                        chevron = true,
                        onClick = onShowAbout,
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Releases page",
                        description = SHELLSURGE_RELEASES_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(SHELLSURGE_RELEASES_URL) } },
                    )
                    DesktopSettingsDivider()
                    DesktopSettingsRow(
                        title = "Source code",
                        description = SHELLSURGE_REPO_URL,
                        chevron = true,
                        onClick = onOpenUrl?.let { open -> { open(SHELLSURGE_REPO_URL) } },
                    )
                }
            }
        }
    }
}
