@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.ai.DisabledTextGenerationBackend
import io.github.lordofpolls.shellwave.core.ai.PromptRefinerCore
import io.github.lordofpolls.shellwave.core.ai.TextGenerationBackend
import io.github.lordofpolls.shellwave.core.prefs.AgentCli
import io.github.lordofpolls.shellwave.core.prefs.AgentCliPreferences
import io.github.lordofpolls.shellwave.core.prefs.DefaultKeyBarDeck
import io.github.lordofpolls.shellwave.core.voice.DesktopAudioRecorder
import io.github.lordofpolls.shellwave.core.voice.FEDORA_WHISPER_INSTALL_CMD
import io.github.lordofpolls.shellwave.core.voice.SpeechToTextBackend
import io.github.lordofpolls.shellwave.core.voice.VoiceSttConfig
import io.github.lordofpolls.shellwave.core.voice.VoiceSttMode
import io.github.lordofpolls.shellwave.core.voice.VoiceSttPreferences
import io.github.lordofpolls.shellwave.core.voice.WhisperModelPreset
import io.github.lordofpolls.shellwave.core.voice.buildAndInstallWhisperCli
import io.github.lordofpolls.shellwave.core.voice.downloadWhisperModel
import io.github.lordofpolls.shellwave.core.voice.probeVoiceReadiness
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.desktop.theme.DesktopSpacing
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.ok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val QUICK_PROMPTS: List<Pair<String, String>> = listOf(
    "Proceed" to "proceed",
    "Looks good" to "looks good, proceed",
    "Explain" to "explain what you did and why",
    "Run tests" to "run tests",
    "Git diff" to "git diff",
    "Git status" to "git status",
    "Undo change" to "undo last change and try an alternate approach",
    "Continue" to "continue",
    "Fix error" to "fix this error and explain the solution",
    "Add comments" to "add clear comments explaining this logic",
)

/**
 * Full-height right-hand slide-in pane hosting the Robot / Agent quick-response controls,
 * tightened to fit at standard desktop heights without scrolling (deliberately omitting Digest /
 * Summarize).
 */
@Composable
fun DesktopAgentSidePane(
    prefs: KeyValueStore,
    agentDeckActive: Boolean,
    onToggleDeck: () -> Unit,
    onSendText: (text: String, sendEnter: Boolean) -> Unit,
    onSendRaw: (control: String) -> Unit,
    onOpenComposerWithText: (initialText: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenReadableOutput: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxHeight(),
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Outlined.SmartToy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "Quick Response",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onOpenReadableOutput != null) {
                    Surface(
                        onClick = onOpenReadableOutput,
                        shape = RoundedCornerShape(DesktopRadii.chip),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.height(26.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Article,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                            )
                            Text("Read", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
                IconAction(
                    Icons.Outlined.SwapHoriz,
                    if (agentDeckActive) "Show Shell Keys" else "Hide Shell Keys",
                    onToggleDeck,
                    size = 28.dp,
                )
                IconAction(
                    Icons.Outlined.Close,
                    "Close agent pane (Ctrl+Shift+R)",
                    onClose,
                    size = 28.dp,
                )
            }
            DesktopSettingsDivider()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AgentMenuContent(
                    prefs = prefs,
                    agentDeckActive = agentDeckActive,
                    onToggleDeck = onToggleDeck,
                    onSendText = onSendText,
                    onSendRaw = onSendRaw,
                    onOpenComposerWithText = onOpenComposerWithText,
                    onOpenReadableOutput = onOpenReadableOutput,
                    defaultAutoDismiss = false,
                    autoDismissLabel = "Close pane after send",
                    showHeaderActions = false,
                    onDismiss = onClose,
                )
            }
        }
    }
}

/**
 * Legacy modal wrapper for the Robot Menu (`AgentQuickResponseSheet` parity, deliberately without
 * the Digest / Summarize button). Desktop sessions now use [DesktopAgentSidePane].
 */
@Composable
fun DesktopAgentMenuDialog(
    prefs: KeyValueStore,
    agentDeckActive: Boolean,
    onToggleDeck: () -> Unit,
    onSendText: (text: String, sendEnter: Boolean) -> Unit,
    onSendRaw: (control: String) -> Unit,
    onOpenComposerWithText: (initialText: String) -> Unit,
    onOpenReadableOutput: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Quick Response", style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AgentMenuContent(
                    prefs = prefs,
                    agentDeckActive = agentDeckActive,
                    onToggleDeck = onToggleDeck,
                    onSendText = onSendText,
                    onSendRaw = onSendRaw,
                    onOpenComposerWithText = onOpenComposerWithText,
                    onOpenReadableOutput = onOpenReadableOutput,
                    defaultAutoDismiss = true,
                    autoDismissLabel = "Dismiss after send",
                    showHeaderActions = true,
                    onDismiss = onDismiss,
                )
            }
        },
        dismissButton = {
            FilledTonalButton(
                onClick = {
                    onDismiss()
                    onOpenComposerWithText("")
                },
                shape = RoundedCornerShape(DesktopRadii.chip),
            ) {
                Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Composer")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun AgentPaneSectionHeader(title: String, hint: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactAgentChip(
    label: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    icon: ImageVector? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
        modifier = Modifier.height(24.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(13.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AgentMenuContent(
    prefs: KeyValueStore,
    agentDeckActive: Boolean,
    onToggleDeck: () -> Unit,
    onSendText: (text: String, sendEnter: Boolean) -> Unit,
    onSendRaw: (control: String) -> Unit,
    onOpenComposerWithText: (initialText: String) -> Unit,
    onOpenReadableOutput: (() -> Unit)?,
    defaultAutoDismiss: Boolean,
    autoDismissLabel: String,
    showHeaderActions: Boolean,
    onDismiss: () -> Unit,
) {
    var enabledAgents by remember { mutableStateOf(AgentCliPreferences.getEnabledAgents(prefs)) }
    var activeAgent by remember { mutableStateOf(AgentCliPreferences.getSelectedAgent(prefs)) }
    var autoDismiss by remember { mutableStateOf(defaultAutoDismiss) }

    fun selectAgent(agent: AgentCli) {
        AgentCliPreferences.setSelectedAgent(prefs, agent)
        enabledAgents = AgentCliPreferences.getEnabledAgents(prefs)
        activeAgent = agent
    }

    fun execute(action: () -> Unit) {
        action()
        if (autoDismiss) onDismiss()
    }

    if (enabledAgents.isNotEmpty() || showHeaderActions) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            enabledAgents.forEach { agent ->
                CompactAgentChip(
                    label = agent.displayName,
                    selected = agent == activeAgent,
                    onClick = { selectAgent(agent) },
                )
            }
            if (showHeaderActions) {
                CompactAgentChip(
                    label = if (agentDeckActive) "Shell Keys" else "Agent Deck",
                    icon = Icons.Outlined.SwapHoriz,
                    onClick = { execute(onToggleDeck) },
                )
                if (onOpenReadableOutput != null) {
                    CompactAgentChip(
                        label = "Read",
                        icon = Icons.AutoMirrored.Outlined.Article,
                        onClick = {
                            if (autoDismiss) onDismiss()
                            onOpenReadableOutput()
                        },
                    )
                }
            }
        }
    }

    // Immediate Decisions & Controls: 2 tight single rows.
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AgentPaneSectionHeader("Decisions")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(
                onClick = { execute { onSendText("y", true) } },
                shape = RoundedCornerShape(DesktopRadii.chip),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(28.dp),
            ) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text("Yes", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Button(
                onClick = { execute { onSendText("n", true) } },
                shape = RoundedCornerShape(DesktopRadii.chip),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(28.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text("No", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            FilledTonalButton(
                onClick = { execute { onSendText("", true) } },
                shape = RoundedCornerShape(DesktopRadii.chip),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(28.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardReturn, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text("Enter", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            (1..4).forEach { num ->
                FilledTonalButton(
                    onClick = { execute { onSendText("$num", true) } },
                    shape = RoundedCornerShape(DesktopRadii.chip),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.weight(1f).height(26.dp),
                ) {
                    MachineText("$num", style = MaterialTheme.typography.labelSmall)
                }
            }
            Button(
                onClick = { execute { onSendRaw("\u0003") } },
                shape = RoundedCornerShape(DesktopRadii.chip),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(26.dp),
            ) {
                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(2.dp))
                Text("Stop", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            FilledTonalButton(
                onClick = { execute { onSendRaw("\u001B") } },
                shape = RoundedCornerShape(DesktopRadii.chip),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(26.dp),
            ) {
                MachineText("ESC", style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    // Agent slash commands.
    activeAgent?.let { agent ->
        DesktopSettingsDivider()
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AgentPaneSectionHeader("Slash commands", "tap sends · ✎ edits")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                agent.slashCommands.forEach { slash ->
                    AgentEditableChip(
                        label = slash,
                        isMonospace = true,
                        highlighted = slash in agent.highlightedCommands,
                        onClick = { execute { onSendText(slash, true) } },
                        onEdit = {
                            if (autoDismiss) onDismiss()
                            onOpenComposerWithText("$slash ")
                        },
                        editDescription = "Edit $slash in composer",
                    )
                }
            }
        }
    }

    // Quick prompts.
    DesktopSettingsDivider()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AgentPaneSectionHeader("Quick prompts")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QUICK_PROMPTS.forEach { (label, command) ->
                AgentEditableChip(
                    label = label,
                    onClick = { execute { onSendText(command, true) } },
                    onEdit = {
                        if (autoDismiss) onDismiss()
                        onOpenComposerWithText(command)
                    },
                    editDescription = "Edit $label in composer",
                )
            }
        }
    }

    // Launch coding agent CLIs (active agent's commands first, primary launcher for others).
    DesktopSettingsDivider()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AgentPaneSectionHeader("Launch")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val orderedAgents = buildList {
                activeAgent?.let(::add)
                enabledAgents.filterNot { it == activeAgent }.forEach(::add)
            }
            orderedAgents.forEach { agent ->
                val commands = if (agent == activeAgent) agent.launchCommands else agent.launchCommands.take(1)
                commands.forEach { launchCmd ->
                    CompactAgentChip(
                        label = launchCmd.label,
                        icon = if (launchCmd.isResume) Icons.Outlined.History else Icons.Outlined.PlayArrow,
                        onClick = {
                            selectAgent(agent)
                            execute { onSendText(launchCmd.command, true) }
                        },
                    )
                }
            }
            CompactAgentChip(
                label = "clear",
                onClick = { execute { onSendText("clear", true) } },
            )
        }
        if (enabledAgents.isEmpty()) {
            Text(
                "Enable CLI agents in Settings → Coding Agents to show slash commands and launch shortcuts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    DesktopSettingsDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .clickable { autoDismiss = !autoDismiss },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = autoDismiss,
            onCheckedChange = null,
            modifier = Modifier.size(18.dp),
        )
        Text(
            autoDismissLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun AgentEditableChip(
    label: String,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    editDescription: String,
    isMonospace: Boolean = false,
    highlighted: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
        modifier = Modifier.height(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clickable(onClick = onClick)
                    .padding(start = 7.dp, end = 3.dp, top = 2.dp, bottom = 2.dp),
            ) {
                if (isMonospace) {
                    MachineText(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                } else {
                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            Box(
                modifier = Modifier
                    .clickable(onClick = onEdit)
                    .padding(start = 2.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)
                    .semantics { contentDescription = editDescription },
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(11.dp))
            }
        }
    }
}

/**
 * Inline Prompt Composer docked inside the keybar bay (`InlinePromptComposer` parity for desktop):
 * supports Enter-to-send (Shift+Enter newline, Ctrl+Enter always sends, Esc closes), expand/collapse,
 * SFTP attachment, AI polish & shell-command translation with Undo, and external status updates
 * (e.g. Linux mic recording / Whisper transcription).
 */
@Composable
fun DesktopInlinePromptComposer(
    text: String,
    onTextChange: (String) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSend: (prompt: String, sendEnter: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    activeAgent: AgentCli? = null,
    textBackend: TextGenerationBackend = DisabledTextGenerationBackend,
    externalStatus: String? = null,
    onUploadFile: (suspend () -> Result<String>?)? = null,
    focusTrigger: Int = 0,
    showCloseButton: Boolean = true,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    isVoiceListening: Boolean = false,
    isVoiceTranscribing: Boolean = false,
    onVoiceClick: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var preTransformText by remember { mutableStateOf<String?>(null) }
    var sendEnter by remember { mutableStateOf(true) }
    var isPolishing by remember { mutableStateOf(false) }
    var isGeneratingCmd by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    // Only grab focus when explicitly triggered (Ctrl+Shift+P, Edit chip, or voice draft),
    // never on initial mount of the always-visible docked composer.
    LaunchedEffect(focusTrigger) {
        if (focusTrigger > 0) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun appendRemotePath(remotePath: String) {
        val updated = when {
            text.isBlank() -> remotePath
            text.endsWith(" ") || text.endsWith("\n") -> "$text$remotePath"
            else -> "$text $remotePath"
        }
        onTextChange(updated)
    }

    fun polish() {
        if (text.isBlank() || isPolishing || isGeneratingCmd) return
        val original = text
        isPolishing = true
        statusMessage = "Refining prompt…"
        scope.launch {
            try {
                val result = PromptRefinerCore.refinePrompt(
                    rawInput = original,
                    activeAgent = activeAgent,
                    backend = textBackend,
                    onProgress = { statusMessage = it },
                )
                if (result.text != original) {
                    preTransformText = original
                    onTextChange(result.text)
                }
                statusMessage = result.statusNotice
                    ?: if (result.text == original) "Prompt already looks clean" else null
            } finally {
                isPolishing = false
            }
        }
    }

    fun generateShellCmd() {
        if (text.isBlank() || isPolishing || isGeneratingCmd) return
        val original = text
        isGeneratingCmd = true
        statusMessage = "Translating to shell command…"
        scope.launch {
            try {
                val result = PromptRefinerCore.generateShellCommand(
                    rawInput = original,
                    backend = textBackend,
                    onProgress = { statusMessage = it },
                )
                if (result.text != original) {
                    preTransformText = original
                    onTextChange(result.text)
                }
                statusMessage = result.statusNotice
                    ?: if (result.text == original) "No command change" else null
            } finally {
                isGeneratingCmd = false
            }
        }
    }

    val maxFieldHeight = if (expanded) 220.dp else 96.dp
    val aiEnabled = text.isNotBlank() && !isPolishing && !isGeneratingCmd
    val displayedStatus = externalStatus ?: statusMessage

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(DesktopRadii.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp, max = maxFieldHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusChanged?.invoke(it.isFocused) }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                event.key == Key.Escape -> {
                                    onClose()
                                    true
                                }
                                event.key == Key.Enter && event.isCtrlPressed -> {
                                    if (text.isNotBlank()) onSend(text, sendEnter)
                                    true
                                }
                                event.key == Key.Enter && !event.isShiftPressed && sendEnter -> {
                                    if (text.isNotBlank()) onSend(text, true)
                                    true
                                }
                                else -> false
                            }
                        },
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text(
                                if (showCloseButton) {
                                    "Message agent or draft a command… (Shift+Enter newline, Esc closes)"
                                } else {
                                    "Message agent or draft a command… (Enter sends, Shift+Enter newline, Esc → terminal)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    },
                )
            }

            displayedStatus?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComposerToolButton(
                        icon = if (expanded) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                        description = if (expanded) "Collapse editor" else "Expand editor",
                        onClick = onToggleExpanded,
                    )
                    if (onUploadFile != null) {
                        ComposerToolButton(
                            icon = Icons.Outlined.AttachFile,
                            description = "Upload and attach file",
                            busy = isUploading,
                            enabled = !isUploading,
                            onClick = {
                                isUploading = true
                                statusMessage = "Uploading file…"
                                scope.launch {
                                    try {
                                        val result = onUploadFile()
                                        if (result == null) {
                                            statusMessage = null
                                        } else {
                                            result.fold(
                                                onSuccess = { remotePath ->
                                                    appendRemotePath(remotePath)
                                                    statusMessage = "Attached $remotePath"
                                                },
                                                onFailure = { err ->
                                                    statusMessage = "Upload failed: ${err.message ?: "SFTP error"}"
                                                },
                                            )
                                        }
                                    } finally {
                                        isUploading = false
                                    }
                                }
                            },
                        )
                    }
                    if (text.isNotBlank()) {
                        ComposerToolButton(
                            icon = Icons.Outlined.AutoAwesome,
                            description = "Polish prompt",
                            busy = isPolishing,
                            enabled = aiEnabled,
                            onClick = ::polish,
                        )
                        ComposerToolButton(
                            icon = Icons.Outlined.Terminal,
                            description = "Translate to shell command",
                            busy = isGeneratingCmd,
                            enabled = aiEnabled,
                            onClick = ::generateShellCmd,
                        )
                    }
                    if (preTransformText != null) {
                        ComposerToolButton(
                            icon = Icons.AutoMirrored.Outlined.Undo,
                            description = "Undo AI edit",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                preTransformText?.let { prior ->
                                    onTextChange(prior)
                                    preTransformText = null
                                    statusMessage = "Restored previous text"
                                }
                            },
                        )
                    }
                    if (text.isNotBlank()) {
                        ComposerToolButton(
                            icon = Icons.Outlined.DeleteOutline,
                            description = "Clear prompt",
                            onClick = {
                                onTextChange("")
                                preTransformText = null
                                statusMessage = null
                            },
                        )
                    }
                }

                if (onVoiceClick != null) {
                    ComposerToolButton(
                        icon = if (isVoiceListening) Icons.Outlined.GraphicEq else Icons.Outlined.Mic,
                        description = when {
                            isVoiceTranscribing -> "Transcribing voice input"
                            isVoiceListening -> "Stop microphone recording"
                            else -> "Start microphone voice input"
                        },
                        busy = isVoiceTranscribing,
                        enabled = !isVoiceTranscribing,
                        tint = if (isVoiceListening) MaterialTheme.colorScheme.error else null,
                        onClick = onVoiceClick,
                    )
                }
                if (showCloseButton) {
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close composer", modifier = Modifier.size(16.dp))
                    }
                }
                FilledTonalIconButton(
                    onClick = { sendEnter = !sendEnter },
                    modifier = Modifier.size(28.dp),
                    shape = RoundedCornerShape(DesktopRadii.chip),
                    colors = if (sendEnter) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardReturn,
                        contentDescription = if (sendEnter) "Send with Enter enabled" else "Paste without Enter",
                        modifier = Modifier.size(15.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = { onSend(text, sendEnter) },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.size(30.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send prompt", modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@Composable
private fun ComposerToolButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    busy: Boolean = false,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color? = null,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.size(28.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                icon,
                contentDescription = description,
                tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Selectable plain-text reader for terminal output (`ReadableOutputSheet` parity), backed by
 * `TerminalTextSanitizer.extractReadableOutput`.
 */
@Composable
fun DesktopReadableOutputDialog(
    title: String,
    extractText: (latestTurnOnly: Boolean) -> String,
    onCopyText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var latestTurnOnly by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }
    val content = remember(latestTurnOnly, refreshTick) { extractText(latestTurnOnly) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Readable output — $title", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = latestTurnOnly,
                        onClick = { latestTurnOnly = true },
                        label = { Text("Latest turn") },
                    )
                    FilterChip(
                        selected = !latestTurnOnly,
                        onClick = { latestTurnOnly = false },
                        label = { Text("Full buffer") },
                    )
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Outlined.Refresh, "Refresh output", { refreshTick++ })
                    IconAction(Icons.Outlined.ContentCopy, "Copy readable output", { onCopyText(content) }, enabled = content.isNotBlank())
                }
                Surface(
                    shape = RoundedCornerShape(DesktopRadii.chip),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 420.dp),
                ) {
                    SelectionContainer {
                        MachineText(
                            content.ifBlank { "(no readable output captured yet)" },
                            style = MaterialTheme.typography.bodySmall,
                            softWrap = true,
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/**
 * Settings section for enabling coding agent CLIs and choosing the default keybar deck.
 */
@Composable
fun CodingAgentsSettingsSection(
    prefs: KeyValueStore,
    defaultDeck: DefaultKeyBarDeck,
    onDefaultDeckChange: (DefaultKeyBarDeck) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    var enabled by remember { mutableStateOf(AgentCliPreferences.getEnabledAgents(prefs).toSet()) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        if (showHeader) {
            SectionLabel("Coding Agents")
        }
        DesktopSettingsSegmentedGroup(
            label = "Default keybar deck",
            options = DefaultKeyBarDeck.entries,
            selected = defaultDeck,
            labelOf = { it.label },
            onSelect = onDefaultDeckChange,
        )
        Text(
            "Choose which CLI coding harnesses appear in Quick Response and Prompt Composer.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AgentCli.entries.forEachIndexed { index, agent ->
            if (index > 0) DesktopSettingsDivider()
            DesktopSettingsSwitch(
                title = agent.displayName,
                description = agent.description,
                checked = agent in enabled,
                onCheckedChange = { checked ->
                    AgentCliPreferences.setAgentEnabled(prefs, agent, checked)
                    enabled = AgentCliPreferences.getEnabledAgents(prefs).toSet()
                },
            )
        }
    }
}

/**
 * Guided Settings section for Linux microphone speech-to-text:
 * - Live readiness checks (mic backend, `whisper-cli`, downloaded GGML models)
 * - 1-click HuggingFace GGML model downloader (Tiny / Base / Small)
 * - Copyable Fedora build command & 1-click local `whisper-cli` builder
 * - OpenAI-compatible server presets (`whisper.cpp`, `Speaches / faster-whisper`, OpenAI API)
 * - 3-second inline mic & transcribe test
 */
@Composable
fun VoiceSttSettingsSection(
    prefs: KeyValueStore,
    onSaveApiKey: suspend (String) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    modelsDir: File = File(System.getProperty("user.home", "."), ".local/share/shellsurge/whisper"),
    installBinDir: File = File(System.getProperty("user.home", "."), ".local/bin"),
    clipboard: PlatformClipboard? = null,
    audioRecorder: DesktopAudioRecorder? = null,
    sttBackend: SpeechToTextBackend? = null,
    onConfigSaved: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val initial = remember { VoiceSttPreferences.load(prefs) }
    var mode by remember { mutableStateOf(initial.mode) }
    var whisperBin by remember { mutableStateOf(initial.whisperBin) }
    var whisperModelPath by remember { mutableStateOf(initial.whisperModelPath) }
    var apiBaseUrl by remember { mutableStateOf(initial.apiBaseUrl) }
    var apiModel by remember { mutableStateOf(initial.apiModel) }
    var apiKey by remember { mutableStateOf("") }
    var saveNote by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    var downloadingPreset by remember { mutableStateOf<WhisperModelPreset?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadStatus by remember { mutableStateOf<String?>(null) }

    var buildingWhisper by remember { mutableStateOf(false) }
    var buildStatus by remember { mutableStateOf<String?>(null) }

    var testingMic by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }

    val config = VoiceSttConfig(
        mode = mode,
        whisperBin = whisperBin.trim(),
        whisperModelPath = whisperModelPath.trim(),
        apiBaseUrl = apiBaseUrl.trim(),
        apiModel = apiModel.trim(),
    )
    val readiness = remember(refreshTick, whisperBin, whisperModelPath, modelsDir) {
        probeVoiceReadiness(config = config, modelsDir = modelsDir)
    }
    LaunchedEffect(mode, readiness.discoveredModels) {
        if (mode == VoiceSttMode.LOCAL_WHISPER_CLI && whisperModelPath.isBlank()) {
            val firstModel = readiness.discoveredModels.firstOrNull()
            if (firstModel != null) {
                whisperModelPath = firstModel.absolutePath
            }
        }
    }

    val validationError = config.validationError()
    val isRemote = mode == VoiceSttMode.OPENAI_COMPATIBLE && !config.isLoopbackBaseUrl

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
        if (showHeader) {
            SectionLabel("Voice input (microphone)")
        }

        // Live readiness pills + refresh action
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ReadinessPill(
                    label = readiness.micBackend?.let { "Mic: $it" } ?: "Mic: missing",
                    ok = readiness.micBackend != null,
                )
                if (mode == VoiceSttMode.LOCAL_WHISPER_CLI) {
                    ReadinessPill(
                        label = if (readiness.whisperBinary != null) "whisper-cli: ready" else "whisper-cli: missing",
                        ok = readiness.whisperBinary != null,
                    )
                    ReadinessPill(
                        label = if (readiness.configuredModelExists) "Model: ready" else "Model: missing",
                        ok = readiness.configuredModelExists,
                    )
                }
            }
            IconAction(Icons.Outlined.Refresh, "Re-check voice setup", { refreshTick++ }, size = 28.dp)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(DesktopSpacing.xs),
        ) {
            listOf(
                VoiceSttMode.DISABLED to "Disabled",
                VoiceSttMode.LOCAL_WHISPER_CLI to "Local Whisper CLI",
                VoiceSttMode.OPENAI_COMPATIBLE to "OpenAI-compatible",
            ).forEach { (candidate, label) ->
                ActionTrayChip(
                    label = label,
                    selected = mode == candidate,
                    onClick = {
                        mode = candidate
                        saveNote = null
                    },
                )
            }
        }

        when (mode) {
            VoiceSttMode.LOCAL_WHISPER_CLI -> {
                // Step 1: Engine
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("1. Engine (whisper-cli)", style = MaterialTheme.typography.labelLarge)
                        val foundBin = readiness.whisperBinary
                        if (foundBin != null) {
                            MachineText(
                                "Found: $foundBin",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusColors.ok(),
                            )
                        } else {
                            Text(
                                if (readiness.canBuildWhisperLocally) {
                                    "whisper-cli isn't installed yet. Build it into ~/.local/bin in one click, or copy the Fedora command."
                                } else {
                                    "Missing build tools (${readiness.missingBuildTools.joinToString(", ")}). Run the Fedora command below in a terminal."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (readiness.canBuildWhisperLocally) {
                                    Button(
                                        enabled = !buildingWhisper,
                                        onClick = {
                                            buildingWhisper = true
                                            buildStatus = "Starting build…"
                                            val buildRoot = modelsDir.parentFile?.resolve("whisper-build")
                                                ?: File(System.getProperty("java.io.tmpdir"), "shellsurge-whisper-build")
                                            scope.launch {
                                                val result = buildAndInstallWhisperCli(
                                                    installBinDir = installBinDir,
                                                    buildRootDir = buildRoot,
                                                    onStatus = { status -> buildStatus = status },
                                                )
                                                result.fold(
                                                    onSuccess = { installed ->
                                                        whisperBin = installed.absolutePath
                                                        val updated = config.copy(whisperBin = installed.absolutePath)
                                                        if (updated.validationError() == null) {
                                                            VoiceSttPreferences.save(prefs, updated)
                                                            onConfigSaved()
                                                        }
                                                        refreshTick++
                                                        buildStatus = "Installed at ${installed.absolutePath}"
                                                    },
                                                    onFailure = { err ->
                                                        buildStatus = "Build failed: ${err.message ?: "error"}"
                                                    },
                                                )
                                                buildingWhisper = false
                                            }
                                        },
                                    ) { Text(if (buildingWhisper) "Building…" else "Build & install whisper-cli") }
                                }
                                if (clipboard != null) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.copyText("Fedora whisper-cli install", FEDORA_WHISPER_INSTALL_CMD)
                                            buildStatus = "Copied Fedora install command."
                                        },
                                    ) { Text("Copy Fedora command") }
                                }
                            }
                            if (buildingWhisper) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        buildStatus?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DesktopTextField(
                            value = whisperBin,
                            onValueChange = { whisperBin = it },
                            label = "Binary path override (blank = auto-detect)",
                            placeholder = "~/.local/bin/whisper-cli",
                        )
                    }
                }

                // Step 2: Model weights
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("2. Whisper model weights", style = MaterialTheme.typography.labelLarge)
                        WhisperModelPreset.entries.forEach { preset ->
                            val targetFile = modelsDir.resolve(preset.fileName)
                            val downloaded = targetFile.isFile
                            val selected = whisperModelPath.trim() == targetFile.absolutePath
                            val isThisDownloading = downloadingPreset == preset
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        preset.displayName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    )
                                    Text(
                                        preset.sizeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (downloaded) {
                                    ActionTrayChip(
                                        label = if (selected) "Selected" else "Use",
                                        selected = selected,
                                        onClick = {
                                            whisperModelPath = targetFile.absolutePath
                                            val updated = config.copy(whisperModelPath = targetFile.absolutePath)
                                            if (updated.validationError() == null) {
                                                VoiceSttPreferences.save(prefs, updated)
                                                onConfigSaved()
                                            }
                                            saveNote = "Selected ${preset.displayName}."
                                        },
                                    )
                                } else {
                                    OutlinedButton(
                                        enabled = downloadingPreset == null,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            downloadingPreset = preset
                                            downloadProgress = 0f
                                            downloadStatus = "Downloading ${preset.displayName}…"
                                            scope.launch {
                                                val result = downloadWhisperModel(
                                                    preset = preset,
                                                    modelsDir = modelsDir,
                                                    onProgress = { read, total ->
                                                        if (total > 0L) {
                                                            downloadProgress = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                                            val mbRead = read / (1024 * 1024)
                                                            val mbTotal = total / (1024 * 1024)
                                                            downloadStatus = "Downloading ${preset.displayName}… ${mbRead}/${mbTotal} MB"
                                                        } else {
                                                            downloadProgress = null
                                                            downloadStatus = "Downloading ${preset.displayName}… ${read / (1024 * 1024)} MB"
                                                        }
                                                    },
                                                )
                                                result.fold(
                                                    onSuccess = { file ->
                                                        whisperModelPath = file.absolutePath
                                                        val updated = config.copy(whisperModelPath = file.absolutePath)
                                                        if (updated.validationError() == null) {
                                                            VoiceSttPreferences.save(prefs, updated)
                                                            onConfigSaved()
                                                        }
                                                        refreshTick++
                                                        downloadStatus = "Downloaded ${preset.displayName}."
                                                    },
                                                    onFailure = { err ->
                                                        downloadStatus = "Download failed: ${err.message ?: "error"}"
                                                    },
                                                )
                                                downloadingPreset = null
                                                downloadProgress = null
                                            }
                                        },
                                    ) { Text(if (isThisDownloading) "…" else "Download") }
                                }
                            }
                            if (isThisDownloading) {
                                val pct = downloadProgress
                                if (pct != null) {
                                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                        downloadStatus?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DesktopTextField(
                            value = whisperModelPath,
                            onValueChange = { whisperModelPath = it },
                            label = "Model file path",
                            placeholder = modelsDir.resolve(WhisperModelPreset.BASE_EN.fileName).absolutePath,
                            isError = validationError != null && whisperModelPath.isNotBlank(),
                        )
                    }
                }
            }
            VoiceSttMode.OPENAI_COMPATIBLE -> {
                Text("Quick presets", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ActionTrayChip(
                        label = "whisper.cpp (:8080)",
                        onClick = {
                            apiBaseUrl = "http://127.0.0.1:8080/v1"
                            apiModel = "whisper-1"
                            saveNote = null
                        },
                    )
                    ActionTrayChip(
                        label = "Speaches (:8000)",
                        onClick = {
                            apiBaseUrl = "http://127.0.0.1:8000/v1"
                            apiModel = "Systran/faster-whisper-base.en"
                            saveNote = null
                        },
                    )
                    ActionTrayChip(
                        label = "OpenAI API",
                        onClick = {
                            apiBaseUrl = "https://api.openai.com/v1"
                            apiModel = "whisper-1"
                            saveNote = null
                        },
                    )
                }
                DesktopTextField(
                    value = apiBaseUrl,
                    onValueChange = { apiBaseUrl = it },
                    label = "STT Base URL",
                    placeholder = "http://127.0.0.1:8000/v1 or https://api.openai.com/v1",
                    isError = validationError != null && apiBaseUrl.isNotBlank(),
                )
                DesktopTextField(
                    value = apiModel,
                    onValueChange = { apiModel = it },
                    label = "STT Model ID",
                    placeholder = "whisper-1",
                )
                DesktopTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = "STT API key",
                    password = true,
                    supportingText = "Blank keeps the sealed key (or falls back to the AI API key).",
                )
                if (isRemote) {
                    Text(
                        "Privacy: recorded audio is sent to ${config.apiBaseUrl} and leaves this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            VoiceSttMode.DISABLED -> Unit
        }

        validationError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                enabled = validationError == null,
                onClick = {
                    VoiceSttPreferences.save(prefs, config)
                    val keyToSave = apiKey.trim()
                    scope.launch {
                        if (keyToSave.isNotEmpty() && mode == VoiceSttMode.OPENAI_COMPATIBLE) {
                            runCatching { onSaveApiKey(keyToSave) }.fold(
                                onSuccess = {
                                    apiKey = ""
                                    saveNote = "Saved (API key sealed in vault)."
                                },
                                onFailure = { err ->
                                    if (err is VaultActionDeferredException) {
                                        apiKey = ""
                                        saveNote = "Create or unlock the vault to finish saving your voice API key."
                                    } else {
                                        saveNote = "Settings saved, but could not seal API key: ${err.message}"
                                    }
                                },
                            )
                        } else {
                            saveNote = "Saved."
                        }
                        onConfigSaved()
                    }
                },
            ) { Text("Save voice settings") }

            if (mode != VoiceSttMode.DISABLED && audioRecorder != null && sttBackend != null) {
                OutlinedButton(
                    enabled = validationError == null && !testingMic,
                    onClick = {
                        VoiceSttPreferences.save(prefs, config)
                        onConfigSaved()
                        testingMic = true
                        testStatus = "Listening (3s)…"
                        scope.launch {
                            try {
                                val keyToSave = apiKey.trim()
                                if (keyToSave.isNotEmpty() && mode == VoiceSttMode.OPENAI_COMPATIBLE) {
                                    val saved = runCatching { onSaveApiKey(keyToSave) }
                                    saved.onSuccess { apiKey = "" }
                                    saved.onFailure { err ->
                                        testStatus = if (err is VaultActionDeferredException) {
                                            apiKey = ""
                                            "Create or unlock the vault first, then retry the mic test."
                                        } else {
                                            "Could not save API key: ${err.message}"
                                        }
                                        return@launch
                                    }
                                }
                                val start = audioRecorder.startRecording(maxDurationMs = 4_000L)
                                if (start.isFailure) {
                                    testStatus = "Mic error: ${start.exceptionOrNull()?.message ?: "unavailable"}"
                                    return@launch
                                }
                                delay(3_000L)
                                testStatus = "Transcribing…"
                                val wav = withContext(Dispatchers.IO) { audioRecorder.stopRecording() }
                                val wavBytes = wav.getOrElse { err ->
                                    testStatus = "Mic error: ${err.message ?: "recording failed"}"
                                    return@launch
                                }
                                val transcript = sttBackend.transcribe(wavBytes)
                                testStatus = transcript.fold(
                                    onSuccess = { text -> "Heard: \"$text\"" },
                                    onFailure = { err -> "STT error: ${err.message ?: "failed"}" },
                                )
                            } finally {
                                testingMic = false
                            }
                        }
                    },
                ) { Text(if (testingMic) "Testing…" else "Test mic (3s)") }
            }
        }
        saveNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        testStatus?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ReadinessPill(label: String, ok: Boolean) {
    val color = if (ok) StatusColors.ok() else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
