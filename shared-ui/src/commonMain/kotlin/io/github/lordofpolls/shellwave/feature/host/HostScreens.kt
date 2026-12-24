package io.github.lordofpolls.shellwave.feature.host

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.db.entities.GroupEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.prefs.HostAutoLaunchPreset
import io.github.lordofpolls.shellwave.core.prefs.HostStartupConfig
import io.github.lordofpolls.shellwave.ssh.validateTmuxSessionName

/**
 * Shared host list + editor (T024): the desktop realization of Android's home/host
 * screens, at desktop density (compact rows, centered dialog). Android's richer
 * screens remain in `:app` for now and adopt these components incrementally;
 * callbacks keep this layer free of Room/Activity concerns.
 */
data class SharedHostDraft(
    val label: String,
    val hostname: String,
    val port: Int,
    val username: String,
    val authType: CredentialType,
    val password: String,
    val keyPath: String,
    val passphrase: String,
    val groupName: String,
    val useTailscale: Boolean,
    val useTailscaleSsh: Boolean = false,
    val resilientSession: Boolean = true,
    val tmuxSessionName: String = "",
    val startupDirectory: String = "",
    val autoLaunchPreset: HostAutoLaunchPreset = HostAutoLaunchPreset.NONE,
    val customAutoLaunchCommand: String = "",
    val color: Int? = null,
    val macAddress: String = "",
)

@Composable
fun HostListPane(
    hosts: List<HostEntity>,
    groups: List<GroupEntity>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onConnect: (HostEntity) -> Unit,
    onEdit: (HostEntity) -> Unit,
    onDeleteRequest: (HostEntity) -> Unit,
    onScripts: (HostEntity) -> Unit,
    onTunnels: (HostEntity) -> Unit,
    onAddHost: () -> Unit,
    onImportConfig: () -> Unit,
    modifier: Modifier = Modifier,
    /** False when an ancestor already scrolls (nested scrollables crash measure). */
    scrollable: Boolean = true,
) {
    val groupById = remember(groups) { groups.associateBy { it.id } }
    val filtered = remember(hosts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) hosts else hosts.filter {
            (it.label ?: "").lowercase().contains(q) ||
                it.hostname.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }
    val grouped = remember(filtered, groups) {
        val byGroup = filtered.groupBy { it.groupId }
        val ordered = groups.mapNotNull { g -> byGroup[g.id]?.takeIf { it.isNotEmpty() }?.let { g to it } }
        val ungrouped = byGroup[null].orEmpty()
        ordered to ungrouped
    }

    Column(if (scrollable) modifier.verticalScroll(rememberScrollState()) else modifier) {
        Row {
            TextButton(onClick = onImportConfig) { Text("Import ~/.ssh/config…") }
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            label = { Text("Search hosts") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.padding(4.dp))
        if (filtered.isEmpty()) {
            Text(
                if (hosts.isEmpty()) "No hosts yet." else "No hosts match “$searchQuery”.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        grouped.first.forEach { (group, groupHosts) ->
            Text(
                group.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 6.dp),
            )
            groupHosts.forEach { host -> HostRow(host, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels) }
        }
        if (grouped.second.isNotEmpty()) {
            if (grouped.first.isNotEmpty()) {
                Text(
                    "Ungrouped",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            grouped.second.forEach { host -> HostRow(host, onConnect, onEdit, onDeleteRequest, onScripts, onTunnels) }
        }
        Spacer(Modifier.padding(6.dp))
        Button(onClick = onAddHost, modifier = Modifier.fillMaxWidth()) {
            Text("Add host")
        }
        @Suppress("UNUSED_EXPRESSION")
        groupById
    }
}

@Composable
private fun HostRow(
    host: HostEntity,
    onConnect: (HostEntity) -> Unit,
    onEdit: (HostEntity) -> Unit,
    onDeleteRequest: (HostEntity) -> Unit,
    onScripts: (HostEntity) -> Unit,
    onTunnels: (HostEntity) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(host.label ?: host.hostname, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${host.username}@${host.hostname}:${host.port}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(onClick = { onConnect(host) }) { Text("Connect") }
        }
        Row {
            TextButton(onClick = { onScripts(host) }) { Text("▶ Scripts") }
            TextButton(onClick = { onTunnels(host) }) { Text("⇄ Tunnels") }
            TextButton(onClick = { onEdit(host) }) { Text("Edit") }
            TextButton(onClick = { onDeleteRequest(host) }) { Text("Delete") }
        }
    }
}

/**
 * Add/edit host dialog (T024). When [initial] is non-null the form is prefilled and
 * blank secret fields mean “keep the stored credential” — the caller decides resealing.
 */
@Composable
fun HostEditorDialog(
    initial: HostEntity?,
    initialGroupName: String = "",
    initialUseTailscale: Boolean = false,
    initialUseTailscaleSsh: Boolean = false,
    initialResilientSession: Boolean = true,
    initialStartupConfig: HostStartupConfig = HostStartupConfig(),
    initialColor: Int? = null,
    initialMacAddress: String = "",
    onDismiss: () -> Unit,
    onSave: (SharedHostDraft) -> Unit,
) {
    val editing = initial != null
    var label by remember(initial?.id) { mutableStateOf(initial?.label ?: "") }
    var hostname by remember(initial?.id) { mutableStateOf(initial?.hostname ?: "127.0.0.1") }
    var port by remember(initial?.id) { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "") }
    var authType by remember(initial?.id) { mutableStateOf(CredentialType.PASSWORD) }
    var password by remember(initial?.id) { mutableStateOf("") }
    var keyPath by remember(initial?.id) {
        mutableStateOf(initial?.let { System.getProperty("user.home")?.let { h -> "$h/.ssh/id_ed25519" } } ?: "")
    }
    var passphrase by remember(initial?.id) { mutableStateOf("") }
    var groupName by remember(initial?.id) { mutableStateOf(initialGroupName) }
    var useTailscale by remember(initial?.id) { mutableStateOf(initialUseTailscale) }
    var useTailscaleSsh by remember(initial?.id) { mutableStateOf(initialUseTailscale && initialUseTailscaleSsh) }
    var resilientSession by remember(initial?.id) { mutableStateOf(initial?.resilientSession ?: initialResilientSession) }
    var tmuxSessionName by remember(initial?.id) { mutableStateOf(initial?.tmuxSessionName.orEmpty()) }
    var startupDirectory by remember(initial?.id) { mutableStateOf(initialStartupConfig.startupDirectory.orEmpty()) }
    var autoLaunchPreset by remember(initial?.id) { mutableStateOf(initialStartupConfig.autoLaunchPreset) }
    var customAutoLaunchCommand by remember(initial?.id) { mutableStateOf(initialStartupConfig.customCommand.orEmpty()) }
    var autoLaunchMenuOpen by remember { mutableStateOf(false) }
    var selectedColor by remember(initial?.id) { mutableStateOf(initial?.color ?: initialColor) }
    var macAddress by remember(initial?.id) { mutableStateOf(initial?.macAddress ?: initialMacAddress) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "Edit host" else "Add host") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(label, { label = it }, label = { Text("Label (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(hostname, { hostname = it }, label = { Text("Hostname") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    groupName, { groupName = it },
                    label = { Text("Group (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useTailscale, {
                        useTailscale = it
                        if (!it) useTailscaleSsh = false
                    })
                    Text("Connect via embedded Tailscale")
                }
                if (useTailscale) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(useTailscaleSsh, { useTailscaleSsh = it })
                        Text("Use Tailscale SSH (keyless)")
                    }
                }
                if (!(useTailscale && useTailscaleSsh)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(authType == CredentialType.PASSWORD, { authType = CredentialType.PASSWORD })
                        Text("Password")
                        RadioButton(authType == CredentialType.PRIVATE_KEY, { authType = CredentialType.PRIVATE_KEY })
                        Text("Private key file")
                    }
                    if (authType == CredentialType.PASSWORD) {
                        OutlinedTextField(
                            password, { password = it },
                            label = {
                                Text(if (editing) "Password (blank = keep current)" else "Password (sealed into the vault)")
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        OutlinedTextField(keyPath, { keyPath = it }, label = { Text("Key file path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            passphrase, { passphrase = it },
                            label = { Text(if (editing) "Key passphrase (blank = keep current)" else "Key passphrase (optional)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Session & Startup", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(resilientSession, { resilientSession = it })
                    Column(Modifier.weight(1f).padding(top = 8.dp)) {
                        Text("Resilient session (tmux)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Reattaches to the same tmux session after reconnect. Falls back to plain shell if tmux isn't installed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val tmuxNameError = if (resilientSession) validateTmuxSessionName(tmuxSessionName) else null
                if (resilientSession) {
                    OutlinedTextField(
                        value = tmuxSessionName,
                        onValueChange = { tmuxSessionName = it },
                        label = { Text("tmux session name (optional)") },
                        placeholder = { Text("shellsurge") },
                        singleLine = true,
                        isError = tmuxNameError != null,
                        supportingText = {
                            Text(
                                tmuxNameError
                                    ?: "Leave blank for 'shellsurge'. Changes apply on next connect.",
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    startupDirectory,
                    { startupDirectory = it },
                    label = { Text("Startup directory (optional)") },
                    placeholder = { Text("~/projects") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Auto-launch on connect", style = MaterialTheme.typography.labelLarge)
                    Box {
                        OutlinedButton(onClick = { autoLaunchMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(autoLaunchPreset.label, modifier = Modifier.weight(1f))
                        }
                        DropdownMenu(expanded = autoLaunchMenuOpen, onDismissRequest = { autoLaunchMenuOpen = false }) {
                            HostAutoLaunchPreset.entries.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text(preset.label) },
                                    onClick = {
                                        autoLaunchPreset = preset
                                        autoLaunchMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
                if (autoLaunchPreset == HostAutoLaunchPreset.CUSTOM) {
                    OutlinedTextField(
                        customAutoLaunchCommand,
                        { customAutoLaunchCommand = it },
                        label = { Text("Custom command") },
                        placeholder = { Text("htop") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Appearance & Optional", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { selectedColor = null }) {
                        Text(
                            "Default",
                            color = if (selectedColor == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    GroupEntity.SWATCHES.take(8).forEach { swatch ->
                        val active = selectedColor == swatch
                        Box(
                            Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(swatch))
                                .then(
                                    if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier,
                                )
                                .clickable { selectedColor = swatch },
                        )
                    }
                }
                OutlinedTextField(
                    macAddress,
                    { macAddress = it },
                    label = { Text("Wake-on-LAN MAC (optional)") },
                    placeholder = { Text("3c:22:fb:01:02:03") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val tmuxNameError = if (resilientSession) validateTmuxSessionName(tmuxSessionName) else null
            TextButton(
                enabled = hostname.isNotBlank() && username.isNotBlank() && port.toIntOrNull() != null && tmuxNameError == null,
                onClick = {
                    onSave(
                        SharedHostDraft(
                            label = label,
                            hostname = hostname.trim(),
                            port = port.toInt(),
                            username = username.trim(),
                            authType = authType,
                            password = password,
                            keyPath = keyPath.trim(),
                            passphrase = passphrase,
                            groupName = groupName.trim(),
                            useTailscale = useTailscale,
                            useTailscaleSsh = useTailscale && useTailscaleSsh,
                            resilientSession = resilientSession,
                            tmuxSessionName = tmuxSessionName.trim(),
                            startupDirectory = startupDirectory.trim(),
                            autoLaunchPreset = autoLaunchPreset,
                            customAutoLaunchCommand = customAutoLaunchCommand.trim(),
                            color = selectedColor,
                            macAddress = macAddress.trim(),
                        )
                    )
                },
            ) { Text(if (editing) "Save changes" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
