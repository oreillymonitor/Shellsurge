@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.terminal.ansiColors
import io.github.lordofpolls.shellwave.terminal.isLightBackground
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.MachineText
import java.io.File
import javax.swing.JFileChooser

private const val MAX_THEME_FILE_BYTES = 1_000_000L

/**
 * Browsable offline Gogh catalog with the same tone filter and search as Android's
 * `GoghLibrarySheet`. Selecting a theme copies its colours onto the current scheme row.
 */
@Composable
internal fun GoghLibraryDialog(
    currentScheme: ColorSchemeEntity,
    onSelect: (ColorSchemeEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val themes by produceState<List<ColorSchemeEntity>?>(initialValue = null) {
        value = loadGoghThemes()
    }
    var tone by remember { mutableStateOf(SchemeTone.ALL) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(themes, tone, query) {
        val q = query.trim().lowercase()
        themes.orEmpty().filter { theme ->
            tone.matches(theme.background) && (q.isEmpty() || theme.name.lowercase().contains(q))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Gogh theme library", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (themes == null) {
                        "Loading offline catalog…"
                    } else {
                        "${filtered.size} of ${themes?.size ?: 0} themes · MIT"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().height(420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DesktopSettingsSegmentedGroup(
                    label = null,
                    options = SchemeTone.entries,
                    selected = tone,
                    labelOf = { it.label },
                    onSelect = { tone = it },
                )
                DesktopTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "Search",
                    placeholder = "Search Gogh themes…",
                    singleLine = true,
                )
                when {
                    themes == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    filtered.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            "No themes match \"$query\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filtered) { theme ->
                            GoghThemeRow(
                                theme = theme,
                                selected = !currentScheme.isBuiltIn && currentScheme.name == theme.name,
                                onClick = { onSelect(theme) },
                            )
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

@Composable
private fun GoghThemeRow(
    theme: ColorSchemeEntity,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val ansi = theme.ansiColors()
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(width = 56.dp, height = 26.dp).clip(RoundedCornerShape(5.dp))
                    .background(Color(theme.background)),
                contentAlignment = Alignment.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ansi.take(8).forEach { colour ->
                        Box(Modifier.size(5.dp).clip(CircleShape).background(Color(colour)))
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    theme.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MachineText(
                    theme.background.toHexLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (isLightBackground(theme.background)) "Light" else "Dark",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun Int.toHexLabel(): String = "#%06X".format(this and 0xFFFFFF)

/**
 * Paste-or-file importer mirroring Android's `ImportColorSchemeDialog`. Parsing is live:
 * the preview and the enabled state of "Use scheme" follow the text field.
 */
@Composable
internal fun ImportColorSchemeDialog(
    onImport: (ColorSchemeEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var rawText by remember { mutableStateOf("") }
    var pickedFileName by remember { mutableStateOf<String?>(null) }
    var fileReadError by remember { mutableStateOf<String?>(null) }

    val parseResult = remember(rawText, pickedFileName) {
        if (rawText.isBlank()) null else importColorScheme(rawText, pickedFileName)
    }
    val parsedScheme = parseResult?.getOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import terminal colours") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Paste or pick a Ghostty, Alacritty, iTerm2 (.itermcolors), Warp, Kitty, Termux, Gogh, " +
                        "or Windows Terminal theme (e.g. from terminalcolors.com or gogh.website).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionTrayChip(
                        label = "Choose file…",
                        onClick = {
                            val picked = pickThemeFile()
                            if (picked != null) {
                                pickedFileName = picked.first
                                rawText = picked.second
                                fileReadError = null
                            }
                        },
                        icon = Icons.Outlined.FileOpen,
                    )
                    pickedFileName?.let { name ->
                        Text(
                            name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                DesktopTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        fileReadError = null
                    },
                    label = "Theme config / JSON / plist",
                    placeholder = "background = #1e1e2e\nforeground = #cdd6f4\n…",
                    singleLine = false,
                )
                when {
                    parsedScheme != null -> {
                        SchemePreviewStrip(parsedScheme)
                        Text(
                            parsedScheme.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    fileReadError != null -> Text(
                        fileReadError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    parseResult != null -> Text(
                        "Could not parse that theme. Check that it contains background, foreground and ANSI colours.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsedScheme != null,
                onClick = { parsedScheme?.let(onImport) },
            ) { Text("Use scheme") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/** Native file chooser for a theme file; returns (display name, capped text) or null. */
private fun pickThemeFile(): Pair<String, String>? {
    val chooser = JFileChooser().apply {
        dialogTitle = "Choose a terminal theme"
        isAcceptAllFileFilterUsed = true
    }
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return null
    val file: File = chooser.selectedFile ?: return null
    if (file.length() > MAX_THEME_FILE_BYTES) return null
    val text = runCatching { file.readText() }.getOrNull() ?: return null
    return file.name to text
}
