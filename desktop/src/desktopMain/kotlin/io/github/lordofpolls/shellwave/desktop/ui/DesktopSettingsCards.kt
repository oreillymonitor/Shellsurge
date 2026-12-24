@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii

/**
 * Searchable desktop Settings sections, mirroring Android's `SettingsSection` / `SettingsSearch.kt`.
 */
enum class DesktopSettingsSection(
    val title: String,
    val keywords: List<String>,
) {
    APPEARANCE(
        title = "Appearance",
        keywords = listOf(
            "theme", "mode", "light", "dark", "system", "colour", "color",
            "accent", "palette", "dynamic", "auto", "schematic", "nothing",
            "amber", "phosphor", "crt", "retro",
        ),
    ),
    TERMINAL(
        title = "Terminal & Input",
        keywords = listOf(
            "font", "size", "line", "height", "cursor", "blink", "scrollback",
            "key", "bar", "quick", "colour", "color", "scheme", "preset", "shortcut",
            "voice", "mic", "microphone", "stt", "speech", "whisper", "cli",
            "openai", "audio", "transcribe", "pipewire", "pulseaudio",
        ),
    ),
    NOTIFICATIONS(
        title = "Notifications",
        keywords = listOf(
            "notification", "notifications", "notify", "alert", "alerts",
            "bell", "flash", "vibrate", "sound", "ntfy", "push", "idle",
            "delay", "osc", "approval", "approvals", "error", "command",
            "urgency", "focused",
        ),
    ),
    CODING_AGENTS(
        title = "Coding Agents",
        keywords = listOf(
            "cli", "harness", "claude", "codex", "opencode", "gemini",
            "antigravity", "robot", "deck", "agent", "shell", "composer",
        ),
    ),
    AI_ASSISTANCE(
        title = "AI Assistance",
        keywords = listOf(
            "ai", "llm", "openrouter", "openai", "custom", "local", "ollama",
            "base", "url", "model", "api", "key", "prompt", "refinement", "polish",
        ),
    ),
    TAILSCALE(
        title = "Tailscale",
        keywords = listOf(
            "tailscale", "tailnet", "headscale", "tsnet", "vpn", "mesh",
            "hostname", "control", "url", "auth", "key", "peers", "forward",
            "auto-start", "autostart", "proxy", "magicdns",
        ),
    ),
    VAULT(
        title = "Vault & Security",
        keywords = listOf(
            "vault", "lock", "unlock", "idle", "timeout", "passphrase",
            "secret", "portal", "credentials", "security",
            "known", "trusted", "fingerprint", "host", "hosts", "key", "keys", "resilient", "tmux",
        ),
    ),
    DATA(
        title = "Backup & Restore",
        keywords = listOf(
            "export", "import", "backup", "restore", "json", "config", "data",
        ),
    ),
    SUPPORT(
        title = "Support Shellwave",
        keywords = listOf(
            "support", "sponsor", "shellwave", "upstream", "lordofpolls",
            "donate", "tip", "github", "play", "fdroid", "f-droid", "fork",
        ),
    ),
    HELP(
        title = "Help & About",
        keywords = listOf(
            "keyboard", "shortcuts", "help", "about", "license", "licence",
            "gpl", "version", "notice", "shellwave", "upstream", "lordofpolls",
            "fork", "source", "releases", "github", "termux",
        ),
    ),
}

/**
 * Filters desktop settings sections using whitespace-separated case-insensitive AND tokens across
 * each section's title and searchable keywords.
 */
fun matchingDesktopSettingsSections(query: String): Set<DesktopSettingsSection> {
    val tokens = query.trim().lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return DesktopSettingsSection.entries.toSet()
    return DesktopSettingsSection.entries.filterTo(linkedSetOf()) { section ->
        val haystackTitle = section.title.lowercase()
        tokens.all { token ->
            haystackTitle.contains(token) || section.keywords.any { kw -> kw.contains(token) }
        }
    }
}

/**
 * Orderly, optionally collapsible settings card mirroring Android's `SettingsGroupCard`.
 */
@Composable
fun DesktopSettingsCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    summary: String? = null,
    badgeText: String? = null,
    badgeColor: Color? = null,
    expanded: Boolean = true,
    onToggleExpanded: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        if (onToggleExpanded == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (icon != null) {
                        DesktopSettingsGroupIcon(icon)
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!badgeText.isNullOrBlank()) {
                        DesktopSettingsBadge(badgeText, badgeColor ?: MaterialTheme.colorScheme.primary)
                    }
                }
                content()
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                            onClick = onToggleExpanded,
                        )
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    if (icon != null) {
                        DesktopSettingsGroupIcon(icon)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!expanded && !summary.isNullOrBlank()) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!badgeText.isNullOrBlank()) {
                        DesktopSettingsBadge(badgeText, badgeColor ?: MaterialTheme.colorScheme.primary)
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                AnimatedVisibility(visible = expanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DesktopSettingsDivider()
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSettingsGroupIcon(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(DesktopRadii.chip))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(15.dp)
                .clearAndSetSemantics {},
        )
    }
}

@Composable
private fun DesktopSettingsBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun DesktopSettingsDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

@Composable
fun DesktopSettingsRow(
    title: String,
    description: String? = null,
    icon: ImageVector? = null,
    badgeText: String? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(role = Role.Button, onClick = onClick),
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(DesktopRadii.chip))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .size(17.dp)
                        .clearAndSetSemantics {},
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (badgeText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (chevron) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clearAndSetSemantics {},
            )
        }
    }
}

@Composable
fun DesktopSettingsSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun <T> DesktopSettingsSegmentedGroup(
    label: String?,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            )
        }
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                ) {
                    Text(
                        text = labelOf(option),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/**
 * 2-column visual colour theme selector matching Android's `ColourThemeSelector`.
 */
@Composable
fun DesktopColourPaletteSelector(
    selected: ColourTheme,
    onSelect: (ColourTheme) -> Unit,
    systemAccentColorArgb: Int? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Colour palette",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
        )
        ColourTheme.entries.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { option ->
                    val isSelected = option == selected
                    val (title, subtitle, dotColor) = when (option) {
                        ColourTheme.DYNAMIC -> Triple(
                            "System Accent",
                            "Follows desktop",
                            systemAccentColorArgb?.let(::Color) ?: Color(0xFF3584E4),
                        )
                        ColourTheme.SCHEMATIC -> Triple(
                            "Schematic",
                            "Lime accent",
                            Color(0xFFA3E635),
                        )
                        ColourTheme.NOTHING -> Triple(
                            "Nothing",
                            "Dot-matrix",
                            Color(0xFFD71921),
                        )
                        ColourTheme.AMBER -> Triple(
                            "Amber",
                            "P3 retro CRT",
                            Color(0xFFFFB000),
                        )
                        ColourTheme.PHOSPHOR -> Triple(
                            "Phosphor",
                            "P1 green CRT",
                            Color(0xFF33FF66),
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.RadioButton) { onSelect(option) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(dotColor, CircleShape),
                                )
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
