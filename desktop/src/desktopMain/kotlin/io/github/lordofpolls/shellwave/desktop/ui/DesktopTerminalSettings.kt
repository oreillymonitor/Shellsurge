@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.core.db.entities.TerminalProfileEntity
import io.github.lordofpolls.shellwave.core.prefs.BellMode
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences
import io.github.lordofpolls.shellwave.desktop.theme.DesktopSpacing
import io.github.lordofpolls.shellwave.terminal.BuiltInColorSchemes
import io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE
import io.github.lordofpolls.shellwave.terminal.LINE_HEIGHT_MULTIPLIER_RANGE
import io.github.lordofpolls.shellwave.terminal.SCROLLBACK_LINES_RANGE
import io.github.lordofpolls.shellwave.terminal.TerminalCursorStyle
import io.github.lordofpolls.shellwave.terminal.TerminalFontFamily
import io.github.lordofpolls.shellwave.terminal.ansiColors
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.PickerRow
import io.github.lordofpolls.shellwave.ui.design.asComposeFontFamily

/**
 * Terminal section of the desktop Settings pane: colour scheme (the 24 built-in presets, the same
 * committed values Android ships), font family, font size, line height, cursor style, cursor
 * blink, scrollback, bell mode and command-notification toggle.
 *
 * Persistence follows Android exactly: the profile and scheme are single Room rows
 * (`terminal_profiles` / `color_schemes`, `$XDG_DATA_HOME/shellsurge/shellsurge.db`) inserted on
 * first edit — which also makes them appear in config export/import; bell and notifications are
 * prefs (`bell_mode`, `notify_command_output` in `$XDG_CONFIG_HOME/shellsurge/prefs.json`).
 *
 * [onApply] runs after a profile/scheme change is committed so the caller can push it to open
 * sessions (engine default + live recolour), mirroring Android's SessionManager hooks.
 */
@Composable
fun TerminalSettingsSection(
    profile: TerminalProfileEntity,
    scheme: ColorSchemeEntity,
    onSaveProfile: (TerminalProfileEntity) -> Unit,
    onSaveScheme: (ColorSchemeEntity) -> Unit,
    onApply: () -> Unit,
    prefs: io.github.lordofpolls.shellwave.platform.KeyValueStore,
    quickBarVisible: Boolean,
    onToggleQuickBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {

        // ---- Colour scheme ---------------------------------------------------------------

        SettingsGroup(title = "Colour scheme") {
            SchemePreviewStrip(scheme)
            PickerRow(
                title = "Preset",
                value = {
                    MachineText(
                        scheme.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
            ) { dismiss ->
                BuiltInColorSchemes.ALL.forEach { preset ->
                    DropdownMenuItemRow(
                        text = preset.name,
                        selected = preset.name == scheme.name,
                        onClick = {
                            dismiss()
                            // A preset selection replaces the stored row's colours; isBuiltIn
                            // stays true until a per-colour edit flips it (Android's rule).
                            onSaveScheme(
                                scheme.copy(
                                    name = preset.name,
                                    isBuiltIn = true,
                                    background = preset.background,
                                    foreground = preset.foreground,
                                    cursor = preset.cursor,
                                    selection = preset.selection,
                                    ansiColorsCsv = preset.ansiColorsCsv,
                                )
                            )
                            onApply()
                        },
                    )
                }
            }
            MachineText(
                "Applied live to open sessions; new sessions reset from it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ---- Font & cursor ----------------------------------------------------------------

        SettingsGroup(title = "Font") {
            val currentFamily = TerminalFontFamily.fromStored(profile.fontFamily)
            PickerRow(
                title = "Family",
                value = {
                    MachineText(
                        currentFamily.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
            ) { dismiss ->
                TerminalFontFamily.entries
                    // CUSTOM needs an Android SAF file picker the JVM target does not have.
                    .filter { it != TerminalFontFamily.CUSTOM }
                    .forEach { family ->
                        DropdownMenuItemRow(
                            text = family.displayName,
                            selected = family == currentFamily,
                            onClick = {
                                dismiss()
                                onSaveProfile(profile.copy(fontFamily = family.name))
                                onApply()
                            },
                        )
                    }
            }
            StepperRow(
                label = "Size",
                value = "%.0f sp".format(profile.fontSizeSp),
                onDecrease = {
                    onSaveProfile(profile.copy(fontSizeSp = (profile.fontSizeSp - 1f).coerceIn(FONT_SIZE_SP_RANGE.start, FONT_SIZE_SP_RANGE.endInclusive)))
                    onApply()
                },
                onIncrease = {
                    onSaveProfile(profile.copy(fontSizeSp = (profile.fontSizeSp + 1f).coerceIn(FONT_SIZE_SP_RANGE.start, FONT_SIZE_SP_RANGE.endInclusive)))
                    onApply()
                },
            )
            StepperRow(
                label = "Line height",
                value = "%.2fx".format(profile.lineHeightMultiplier),
                onDecrease = {
                    onSaveProfile(
                        profile.copy(
                            lineHeightMultiplier = (profile.lineHeightMultiplier - 0.05f)
                                .coerceIn(LINE_HEIGHT_MULTIPLIER_RANGE.start, LINE_HEIGHT_MULTIPLIER_RANGE.endInclusive)
                        )
                    )
                    onApply()
                },
                onIncrease = {
                    onSaveProfile(
                        profile.copy(
                            lineHeightMultiplier = (profile.lineHeightMultiplier + 0.05f)
                                .coerceIn(LINE_HEIGHT_MULTIPLIER_RANGE.start, LINE_HEIGHT_MULTIPLIER_RANGE.endInclusive)
                        )
                    )
                    onApply()
                },
            )
        }

        SettingsGroup(title = "Cursor") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
                TerminalCursorStyle.entries.forEach { style ->
                    ActionTrayChip(
                        style.displayName,
                        { onSaveProfile(profile.copy(cursorStyle = style.name)); onApply() },
                        selected = style.name == profile.cursorStyle,
                    )
                }
            }
            CheckboxRow(
                label = "Blinking cursor",
                checked = profile.cursorBlink,
                onCheckedChange = { onSaveProfile(profile.copy(cursorBlink = it)); onApply() },
            )
        }

        // ---- Behaviour --------------------------------------------------------------------

        SettingsGroup(title = "Behaviour") {
            var scrollbackText by remember(profile.scrollbackLines) {
                mutableStateOf(profile.scrollbackLines.toString())
            }
            DesktopTextField(
                value = scrollbackText,
                onValueChange = { text -> scrollbackText = text.filter { c -> c.isDigit() } },
                label = "Scrollback lines",
                supportingText = "${SCROLLBACK_LINES_RANGE.first}–${SCROLLBACK_LINES_RANGE.last}; applied to new sessions",
                modifier = Modifier.fillMaxWidth(),
            )
            ActionTrayChip(
                "Apply scrollback",
                {
                    scrollbackText.toIntOrNull()
                        ?.takeIf { it in SCROLLBACK_LINES_RANGE }
                        ?.let { lines -> onSaveProfile(profile.copy(scrollbackLines = lines)); onApply() }
                },
                enabled = scrollbackText.toIntOrNull()?.let { it in SCROLLBACK_LINES_RANGE } == true &&
                    scrollbackText.toIntOrNull() != profile.scrollbackLines,
                icon = Icons.Outlined.Add,
            )

            var bellMode by remember { mutableStateOf(BellPreferences.get(prefs)) }
            Text("Bell", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm)) {
                BellMode.entries.forEach { mode ->
                    ActionTrayChip(
                        BellPreferences.modeName(mode),
                        {
                            bellMode = mode
                            BellPreferences.set(prefs, mode)
                        },
                        selected = mode == bellMode,
                    )
                }
            }
            MachineText(
                "Notify posts a desktop notification; Vibrate flashes a BEL chip in the toolbar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            var commandNotify by remember { mutableStateOf(NotificationPreferences.isCommandNotifyEnabled(prefs)) }
            CheckboxRow(
                label = "Command-finished notifications",
                checked = commandNotify,
                onCheckedChange = {
                    commandNotify = it
                    NotificationPreferences.setCommandNotifyEnabled(prefs, it)
                },
            )
        }

        // ---- Quick bar --------------------------------------------------------------------

        SettingsGroup(title = "Quick bar") {
            CheckboxRow(
                label = "Show the quick bar under the terminal",
                checked = quickBarVisible,
                onCheckedChange = { checked -> if (checked != quickBarVisible) onToggleQuickBar() },
            )
            MachineText(
                "Ctrl+Shift+K toggles it in any session. Ctrl and Alt latch for the next key, " +
                    "from the bar or the physical keyboard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The stored scheme's own 16 ANSI colours plus foreground/background/cursor, as swatches. */
@Composable
private fun SchemePreviewStrip(scheme: ColorSchemeEntity) {
    val ansi = scheme.ansiColors()
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        color = Color(scheme.background),
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ansi.forEach { colour ->
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(colour)))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(scheme.foreground)))
                MachineText(
                    "fg",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(scheme.foreground),
                )
                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(scheme.cursor)))
                MachineText(
                    "cursor",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(scheme.cursor),
                )
            }
        }
    }
}

/** A `PickerRow` menu entry with a check mark for the selected option. */
@Composable
private fun DropdownMenuItemRow(text: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        onClick = onClick,
        trailingIcon = if (selected) {
            { Text("✓", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
    )
}

/** Label left, value + minus/plus chips right; one shared shape for every numeric setting. */
@Composable
private fun StepperRow(
    label: String,
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f))
        MachineText(value, style = MaterialTheme.typography.bodyMedium)
        IconAction(Icons.Outlined.Remove, "Decrease $label", onDecrease)
        IconAction(Icons.Outlined.Add, "Increase $label", onIncrease)
    }
}
