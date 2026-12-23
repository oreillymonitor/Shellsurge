@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.notify.DesktopNotificationPreferences
import io.github.lordofpolls.shellwave.core.notify.DesktopNtfyClient
import io.github.lordofpolls.shellwave.core.notify.NtfyConfig
import io.github.lordofpolls.shellwave.core.notify.NtfyDeliveryRule
import io.github.lordofpolls.shellwave.core.prefs.BellMode
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.NotificationFilter
import io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences
import io.github.lordofpolls.shellwave.core.prefs.OutputIdleDelay
import io.github.lordofpolls.shellwave.desktop.theme.DesktopSpacing
import io.github.lordofpolls.shellwave.platform.DesktopPlatformNotifier
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.ok
import kotlinx.coroutines.launch

/**
 * Desktop Notifications settings card restoring Android's `Notifications` controls in a
 * Linux-native layout: smart output watcher alerts, GNOME urgency mapping, optional alert sound,
 * terminal bell, and an optional `ntfy` push relay.
 */
@Composable
fun DesktopNotificationsSettingsSection(
    prefs: KeyValueStore,
    notifier: DesktopPlatformNotifier,
    ntfyClient: DesktopNtfyClient? = null,
    onSaveNtfyToken: suspend (String) -> Unit = {},
    onClearNtfyToken: suspend () -> Unit = {},
    hasStoredNtfyToken: Boolean = false,
    onChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val notifySendAvailable = remember { notifier.isNotifySendAvailable() }
    val soundAvailable = remember { notifier.isSoundAvailable() }

    var commandNotifyEnabled by remember { mutableStateOf(NotificationPreferences.isCommandNotifyEnabled(prefs)) }
    var notificationFilter by remember { mutableStateOf(NotificationPreferences.getNotificationFilter(prefs)) }
    var outputIdleDelay by remember { mutableStateOf(NotificationPreferences.getIdleDelay(prefs)) }
    var notifyOnFocused by remember { mutableStateOf(NotificationPreferences.isNotifyOnActiveTab(prefs)) }
    var criticalUrgency by remember { mutableStateOf(DesktopNotificationPreferences.isCriticalUrgencyEnabled(prefs)) }
    var soundEnabled by remember { mutableStateOf(DesktopNotificationPreferences.isDesktopSoundEnabled(prefs)) }
    var bellMode by remember { mutableStateOf(BellPreferences.get(prefs)) }
    var desktopTestStatus by remember { mutableStateOf<String?>(null) }

    val initialNtfy = remember { DesktopNotificationPreferences.loadNtfyConfig(prefs) }
    var ntfyEnabled by remember { mutableStateOf(initialNtfy.enabled) }
    var ntfyServerUrl by remember { mutableStateOf(initialNtfy.serverUrl) }
    var ntfyTopic by remember { mutableStateOf(initialNtfy.topic) }
    var ntfyRule by remember { mutableStateOf(initialNtfy.deliveryRule) }
    var ntfyIdleText by remember { mutableStateOf(initialNtfy.idleThresholdMinutes.toString()) }
    var ntfyTokenDraft by remember { mutableStateOf("") }
    var storedTokenPresent by remember(hasStoredNtfyToken) { mutableStateOf(hasStoredNtfyToken) }
    var ntfyStatus by remember { mutableStateOf<String?>(null) }
    var ntfyTesting by remember { mutableStateOf(false) }

    val draftNtfyConfig = NtfyConfig(
        enabled = ntfyEnabled,
        serverUrl = ntfyServerUrl.trim(),
        topic = ntfyTopic.trim(),
        deliveryRule = ntfyRule,
        idleThresholdMinutes = ntfyIdleText.toIntOrNull() ?: 0,
    )
    val ntfyValidationError = draftNtfyConfig.validationError()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        // Desktop backend readiness + test button.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (notifySendAvailable) "notify-send ready" else "notify-send missing (install libnotify)",
                style = MaterialTheme.typography.bodySmall,
                color = if (notifySendAvailable) StatusColors.ok() else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val result = notifier.sendTestNotification(playSound = soundEnabled)
                    desktopTestStatus = result.fold(
                        onSuccess = { "Test alert sent." },
                        onFailure = { it.message ?: "Failed to send test alert." },
                    )
                },
            ) {
                Text("Test alert")
            }
        }
        desktopTestStatus?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        DesktopSettingsDivider()

        DesktopSettingsSwitch(
            title = "Command & output alerts",
            description = "Alert when a command or coding agent finishes or needs input.",
            checked = commandNotifyEnabled,
            onCheckedChange = {
                commandNotifyEnabled = it
                NotificationPreferences.setCommandNotifyEnabled(prefs, it)
                onChanged()
            },
        )

        AnimatedVisibility(visible = commandNotifyEnabled) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                DesktopSettingsSegmentedGroup(
                    label = "Notify on",
                    description = "All turns, important (approvals & errors), or approvals only.",
                    options = NotificationFilter.entries,
                    selected = notificationFilter,
                    labelOf = { it.label },
                    onSelect = {
                        notificationFilter = it
                        NotificationPreferences.setNotificationFilter(prefs, it)
                        onChanged()
                    },
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Idle settle delay", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Wait after output settles before alerting. 'OSC only' uses explicit shell/agent hooks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutputIdleDelay.entries.forEach { delay ->
                            ActionTrayChip(
                                label = delay.label,
                                selected = outputIdleDelay == delay,
                                onClick = {
                                    outputIdleDelay = delay
                                    NotificationPreferences.setIdleDelay(prefs, delay)
                                    onChanged()
                                },
                            )
                        }
                    }
                }

                DesktopSettingsSwitch(
                    title = "Alert while window is focused",
                    description = "Useful on multi-monitor setups when ShellSurge is visible on a side screen.",
                    checked = notifyOnFocused,
                    onCheckedChange = {
                        notifyOnFocused = it
                        NotificationPreferences.setNotifyOnActiveTab(prefs, it)
                        onChanged()
                    },
                )

                DesktopSettingsSwitch(
                    title = "Critical urgency for approvals & errors",
                    description = "Uses notify-send --urgency=critical so GNOME keeps them pinned.",
                    checked = criticalUrgency,
                    onCheckedChange = {
                        criticalUrgency = it
                        DesktopNotificationPreferences.setCriticalUrgencyEnabled(prefs, it)
                        onChanged()
                    },
                )

                DesktopSettingsSwitch(
                    title = "Play alert sound",
                    description = if (soundAvailable) {
                        "Plays a subtle freedesktop chime (complete / bell)."
                    } else {
                        "Install canberra-gtk-play or paplay to enable alert sounds."
                    },
                    checked = soundEnabled,
                    onCheckedChange = {
                        soundEnabled = it
                        DesktopNotificationPreferences.setDesktopSoundEnabled(prefs, it)
                        onChanged()
                    },
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Works automatically for commands and coding agents. Emit OSC 133;D;$? or OSC 9 / OSC 777 for instant hooks. Background tabs also show an attention dot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        DesktopSettingsDivider()

        DesktopSettingsSegmentedGroup(
            label = "Terminal bell",
            description = "Flash highlights the BEL chip in the toolbar; Notify posts a desktop alert.",
            options = BellMode.entries,
            selected = bellMode,
            labelOf = { mode ->
                when (mode) {
                    BellMode.SILENT -> "Silent"
                    BellMode.VIBRATE -> "Flash"
                    BellMode.NOTIFY -> "Notify"
                }
            },
            onSelect = { mode ->
                bellMode = mode
                BellPreferences.set(prefs, mode)
                onChanged()
            },
        )

        DesktopSettingsDivider()

        // ---- ntfy Push Relay -------------------------------------------------------------

        SectionLabel("ntfy Push Relay")
        DesktopSettingsSwitch(
            title = "Push alerts to phone / watch (ntfy)",
            description = "Relay ShellSurge alerts via ntfy.sh or a self-hosted server (HTTP allowed on localhost/Tailscale).",
            checked = ntfyEnabled,
            onCheckedChange = { enabled ->
                ntfyEnabled = enabled
                val next = draftNtfyConfig.copy(enabled = enabled)
                if (next.validationError() == null || !enabled) {
                    DesktopNotificationPreferences.saveNtfyConfig(prefs, next.copy(
                        idleThresholdMinutes = next.idleThresholdMinutes.coerceIn(1, 120),
                    ))
                    onChanged()
                }
                ntfyStatus = null
            },
        )

        AnimatedVisibility(visible = ntfyEnabled) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            ) {
                DesktopTextField(
                    value = ntfyServerUrl,
                    onValueChange = {
                        ntfyServerUrl = it
                        ntfyStatus = null
                    },
                    label = "Server URL",
                    placeholder = NtfyConfig.DEFAULT_SERVER_URL,
                    isError = ntfyValidationError != null && ntfyServerUrl.isNotBlank(),
                )
                DesktopTextField(
                    value = ntfyTopic,
                    onValueChange = {
                        ntfyTopic = it
                        ntfyStatus = null
                    },
                    label = "Topic",
                    placeholder = "shellsurge-your-unique-topic",
                    isError = ntfyValidationError != null && ntfyTopic.isNotBlank(),
                )
                DesktopTextField(
                    value = ntfyTokenDraft,
                    onValueChange = { ntfyTokenDraft = it },
                    label = "Auth token (optional)",
                    password = true,
                    supportingText = if (storedTokenPresent) {
                        "A sealed token is stored. Leave blank to keep it."
                    } else {
                        "Optional Bearer token or 'Basic ...' value, sealed in the vault."
                    },
                )
                if (storedTokenPresent) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                scope.launch {
                                    onClearNtfyToken()
                                    storedTokenPresent = false
                                    ntfyStatus = "Cleared stored ntfy token."
                                }
                            },
                        ) { Text("Clear token") }
                    }
                }
                DesktopSettingsSegmentedGroup(
                    label = "When to push",
                    options = NtfyDeliveryRule.entries,
                    selected = ntfyRule,
                    labelOf = { it.label },
                    onSelect = {
                        ntfyRule = it
                        ntfyStatus = null
                    },
                )
                if (ntfyRule == NtfyDeliveryRule.WHEN_IDLE) {
                    DesktopTextField(
                        value = ntfyIdleText,
                        onValueChange = { ntfyIdleText = it.filter(Char::isDigit) },
                        label = "Idle threshold (minutes)",
                        placeholder = "2",
                    )
                }
                ntfyValidationError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        enabled = ntfyValidationError == null,
                        onClick = {
                            DesktopNotificationPreferences.saveNtfyConfig(prefs, draftNtfyConfig)
                            val tokenToSave = ntfyTokenDraft.trim()
                            scope.launch {
                                if (tokenToSave.isNotEmpty()) {
                                    runCatching { onSaveNtfyToken(tokenToSave) }.fold(
                                        onSuccess = {
                                            ntfyTokenDraft = ""
                                            storedTokenPresent = true
                                            ntfyStatus = "Saved (token sealed in vault)."
                                        },
                                        onFailure = { err ->
                                            if (err is VaultActionDeferredException) {
                                                ntfyTokenDraft = ""
                                                ntfyStatus = "Create or unlock the vault to finish saving your ntfy token."
                                            } else {
                                                ntfyStatus = "Could not save token: ${err.message}"
                                            }
                                        },
                                    )
                                } else {
                                    ntfyStatus = "Saved."
                                }
                                onChanged()
                            }
                        },
                    ) { Text("Save ntfy") }

                    if (ntfyClient != null) {
                        OutlinedButton(
                            enabled = ntfyValidationError == null && !ntfyTesting,
                            onClick = {
                                ntfyTesting = true
                                ntfyStatus = "Sending test push…"
                                scope.launch {
                                    val tokenToSave = ntfyTokenDraft.trim()
                                    if (tokenToSave.isNotEmpty()) {
                                        onSaveNtfyToken(tokenToSave)
                                        ntfyTokenDraft = ""
                                        storedTokenPresent = true
                                    }
                                    val result = ntfyClient.send(
                                        title = "ShellSurge test",
                                        body = "ntfy push relay is configured and working.",
                                        isUrgent = false,
                                        force = true,
                                        configOverride = draftNtfyConfig,
                                    )
                                    ntfyStatus = result.fold(
                                        onSuccess = { "Test push sent to ${draftNtfyConfig.topic}." },
                                        onFailure = { "ntfy error: ${it.message ?: "failed"}" },
                                    )
                                    ntfyTesting = false
                                }
                            },
                        ) { Text(if (ntfyTesting) "Sending…" else "Send test ntfy") }
                    }
                }
                ntfyStatus?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
