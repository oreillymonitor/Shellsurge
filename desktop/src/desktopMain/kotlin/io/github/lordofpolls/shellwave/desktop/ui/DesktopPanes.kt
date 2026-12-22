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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.lordofpolls.shellwave.ui.design.Wordmark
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
    val searching = searchQuery.isNotBlank()

    Column(modifier.fillMaxSize()) {
        PaneHeader(
            title = { Wordmark() },
            actions = {
                IconAction(Icons.Outlined.FileOpen, "Import from ~/.ssh/config", onImportSshConfig)
                IconAction(Icons.Outlined.Add, "Add host (Ctrl+Shift+T)", onAddHost)
            },
        )
        Box(Modifier.padding(horizontal = 12.dp)) {
            SearchField(searchQuery, onSearchChange, placeholder = "Search hosts")
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                        HostCardItem(host, Color(group.color), sessionsByHost, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels)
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
                    HostCardItem(host, null, sessionsByHost, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels)
                }
            }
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
) {
    Column(modifier.fillMaxSize()) {
        PaneHeader(title = { PaneTitle("Sessions") })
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
@Composable
fun ScriptsPane(
    scripts: List<ScriptEntity>,
    hosts: List<HostEntity>,
    onOpenForHost: (HostEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hostById = remember(hosts) { hosts.associateBy { it.id } }
    Column(modifier.fillMaxSize()) {
        PaneHeader(title = { PaneTitle("Scripts") })
        if (scripts.isEmpty()) {
            EmptyState("No saved scripts. Open Scripts from a host card to create one.")
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(scripts, key = { it.id }) { script ->
                    val target = script.targetHostId?.let { hostById[it] }
                    val open: (() -> Unit)? = target?.let { host -> { onOpenForHost(host) } }
                    val body: @Composable () -> Unit = {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(script.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MachineText(
                                script.mode.lowercase().replace('_', ' ') + " · " +
                                    (target?.let { it.label ?: it.hostname } ?: "any host"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (open != null) Card(onClick = open, modifier = Modifier.fillMaxWidth()) { body() }
                    else Card(modifier = Modifier.fillMaxWidth()) { body() }
                }
            }
        }
    }
}

// ---- Keys -----------------------------------------------------------------------------------

/** Keys destination: stored credentials, read-only for now (add/import/delete is Step 6). */
@Composable
fun KeysPane(credentials: List<CredentialEntity>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        PaneHeader(title = { PaneTitle("Keys") })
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

private fun ColourTheme.chipLabel(): String = when (this) {
    ColourTheme.DYNAMIC -> "Auto"
    ColourTheme.SCHEMATIC -> "Schematic"
    ColourTheme.NOTHING -> "Nothing"
    ColourTheme.AMBER -> "Amber"
    ColourTheme.PHOSPHOR -> "Phosphor"
}

private fun ThemeMode.chipLabel(): String = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

/**
 * Settings destination. Everything the old sidebar bottom half offered (vault lock + idle
 * timeout, tailnet, AI, config export/import, shortcuts, about) lives here unchanged, plus the
 * Appearance controls that bind the persisted theme mode and colour theme.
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
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
    onShowShortcuts: () -> Unit,
    onShowAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        PaneHeader(title = { PaneTitle("Settings") })
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsGroup(title = "Appearance") {
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        ActionTrayChip(mode.chipLabel(), { onThemeMode(mode) }, selected = mode == themeMode)
                    }
                }
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColourTheme.entries.forEach { theme ->
                        ActionTrayChip(theme.chipLabel(), { onColourTheme(theme) }, selected = theme == colourTheme)
                    }
                }
            }

            SettingsGroup(title = "Vault") {
                if (vaultUnlocked) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Unlocked", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        ActionTrayChip("Lock vault", onLockVault, icon = Icons.Outlined.Lock)
                    }
                    var idleText by remember(vaultIdleMinutes) { mutableStateOf(vaultIdleMinutes.toString()) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = idleText,
                            onValueChange = { idleText = it.filter { c -> c.isDigit() } },
                            label = { Text("Idle lock (min, 0 = never)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = idleText.toIntOrNull() != null,
                            onClick = { idleText.toIntOrNull()?.let(onVaultIdleMinutesChange) },
                        ) { Text("Apply") }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Locked", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            SettingsGroup { tailnet() }

            SettingsGroup(title = "Terminal") { terminal() }
            SettingsGroup { ai() }

            SettingsGroup(title = "Data") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTrayChip("Export config", onExportConfig)
                    ActionTrayChip("Import config", onImportConfig)
                }
            }

            SettingsGroup(title = "Help") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTrayChip("Keyboard shortcuts", onShowShortcuts)
                    ActionTrayChip("About", onShowAbout)
                }
            }
        }
    }
}
