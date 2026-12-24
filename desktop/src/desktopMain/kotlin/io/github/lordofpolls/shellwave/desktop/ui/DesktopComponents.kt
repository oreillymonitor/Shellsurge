@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Code
import io.github.lordofpolls.shellwave.ssh.customTmuxSessionName
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.desktop.theme.DesktopSpacing
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.TunnelState
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.StatusSquareSize
import io.github.lordofpolls.shellwave.ui.design.crit
import io.github.lordofpolls.shellwave.ui.design.neutral
import io.github.lordofpolls.shellwave.ui.design.ok
import io.github.lordofpolls.shellwave.ui.design.warn

/** Icon button with a hover tooltip. Every icon-only control on desktop needs the tooltip. */
@Composable
fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
    size: Dp = DesktopDims.iconButton,
) {
    TooltipArea(
        tooltip = {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 4.dp,
            ) {
                Text(
                    description,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
        delayMillis = 450,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp)),
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(size)) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(DesktopDims.iconGlyph),
            )
        }
    }
}

/** Pane title row: [title] on the left, [actions] right-aligned. */
@Composable
fun PaneHeader(
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DesktopDims.paneHeader)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { title() }
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

@Composable
fun PaneTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** `titleSmall` section label, as used for "Saved hosts" / "Recent" on the Android home screen. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Grouped settings block: optional title, then rows on a bordered `surfaceContainerLow` card. */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            shape = RoundedCornerShape(DesktopRadii.card),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { content() }
        }
    }
}

/** Dense (36dp) search field; an `OutlinedTextField` is 56dp, which eats a third of a sidebar. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(DesktopDims.controlHeight),
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                modifier = Modifier.size(DesktopDims.iconGlyph),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (value.isNotEmpty()) {
                IconAction(Icons.Outlined.Close, "Clear search", { onValueChange("") }, size = 28.dp)
            }
        }
    }
}

// ---- session status (same words and colours as the Android StatusMarker) --------------------

fun DesktopSshSession.Status.word(): String = when (this) {
    DesktopSshSession.Status.Idle -> "IDLE"
    DesktopSshSession.Status.Connecting -> "CONNECTING"
    DesktopSshSession.Status.Connected -> "LIVE"
    is DesktopSshSession.Status.Disconnected -> "CLOSED"
    is DesktopSshSession.Status.Failed -> "FAILED"
}

@Composable
fun DesktopSshSession.Status.color(): Color = when (this) {
    DesktopSshSession.Status.Connected -> StatusColors.ok()
    DesktopSshSession.Status.Connecting -> StatusColors.warn()
    is DesktopSshSession.Status.Failed -> StatusColors.crit()
    DesktopSshSession.Status.Idle, is DesktopSshSession.Status.Disconnected -> StatusColors.neutral()
}

/** The 8dp status square alone, for dense strips such as tabs. */
@Composable
fun SessionStatusSquare(status: DesktopSshSession.Status, modifier: Modifier = Modifier) {
    Box(modifier.size(StatusSquareSize).background(status.color()))
}

/** Square plus uppercase word, matching Android's `StatusMarker`. */
@Composable
fun SessionStatusMarker(status: DesktopSshSession.Status, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SessionStatusSquare(status)
        MachineText(status.word(), color = status.color(), style = MaterialTheme.typography.labelSmall)
    }
}

/** Marker for a host's open session, shown only while it is live or connecting. */
@Composable
private fun HostLiveMarker(session: DesktopSshSession?) {
    if (session == null) return
    val status by session.status.collectAsState()
    if (status == DesktopSshSession.Status.Connected || status == DesktopSshSession.Status.Connecting) {
        SessionStatusMarker(status)
    }
}

// ---- host card ------------------------------------------------------------------------------

/**
 * Port of Android's `HostCard`: icon tinted by accent, name + live marker, `user@host[:port]` in
 * the mono face, chevron that expands an action tray. Click connects. The tray exposes the
 * actions the desktop already had (scripts, tunnels, edit, delete); nothing is added or dropped.
 */
@Composable
fun DesktopHostCard(
    host: HostEntity,
    accent: Color?,
    session: DesktopSshSession?,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onScripts: () -> Unit,
    onTunnels: () -> Unit,
    modifier: Modifier = Modifier,
    onDuplicate: (() -> Unit)? = null,
    onOpenNewTab: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val displayName = host.label ?: host.hostname
    val identity = "${host.username}@${host.hostname}" + if (host.port == 22) "" else ":${host.port}"
    val customTmux = if (host.resilientSession) customTmuxSessionName(host.tmuxSessionName) else null

    Card(onClick = onConnect, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.Dns,
                    contentDescription = null,
                    tint = accent ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        HostLiveMarker(session)
                    }
                    MachineText(
                        identity,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (customTmux != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            MachineText(
                                "tmux: $customTmux",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                IconAction(
                    icon = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    description = if (expanded) "Hide options for $displayName" else "Show options for $displayName",
                    onClick = { expanded = !expanded },
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ActionTrayChip("Connect", onConnect, icon = Icons.Outlined.PlayArrow)
                        if (onOpenNewTab != null && session != null && host.resilientSession) {
                            ActionTrayChip("New tab", onOpenNewTab, icon = Icons.Outlined.Add)
                        }
                        ActionTrayChip("Scripts", onScripts, icon = Icons.Outlined.Code)
                        ActionTrayChip("Tunnels", onTunnels, icon = Icons.Outlined.SwapHoriz)
                        ActionTrayChip("Edit", onEdit, icon = Icons.Outlined.Edit)
                        if (onDuplicate != null) {
                            ActionTrayChip("Duplicate", onDuplicate, icon = Icons.Outlined.ContentCopy)
                        }
                        ActionTrayChip("Delete", onDelete, icon = Icons.Outlined.Delete, destructive = true)
                    }
                }
            }
        }
    }
}

// ---- dialog primitives -----------------------------------------------------------------------

/**
 * Dense (36dp) labeled input for dialogs and panels. An `OutlinedTextField` is 56dp, which in a
 * 28dp-radius desktop dialog reads as oversized chrome; the visual language (outline, focus state,
 * error color) is the M3 token set, only the density differs. [singleLine] = false renders a
 * multi-line body with a 96dp floor for snippets.
 */
@Composable
fun DesktopTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    password: Boolean = false,
    isError: Boolean = false,
    supportingText: String? = null,
    onSubmit: (() -> Unit)? = null,
    autoFocus: Boolean = false,
    externalFocusRequester: FocusRequester? = null,
) {
    val borderColor = if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val focusRequester = externalFocusRequester ?: if (autoFocus) remember { FocusRequester() } else null
    if (focusRequester != null && autoFocus) {
        LaunchedEffect(autoFocus) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(DesktopRadii.chip),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, borderColor),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .then(
                        if (onSubmit != null && singleLine) {
                            Modifier.onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                    !event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed
                                ) {
                                    onSubmit()
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .then(if (singleLine) Modifier.height(DesktopDims.controlHeight) else Modifier.heightIn(min = 96.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (supportingText != null) {
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Confirm button for destructive actions (delete host, reject a changed host key). */
@Composable
fun DestructiveTextButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(label) }
}

/** One shortcut row: the action on the left, the key chord in the mono face on the right. */
@Composable
fun ShortcutRow(action: String, keys: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(action, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        MachineText(keys, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * Live state of a saved port forward, matching Android's status-word convention: RUNNING is ok,
 * FAILED is crit with its error text, STOPPED and "never started" are neutral machine truth.
 */
@Composable
fun TunnelStatusMarker(state: TunnelState?, error: String?, modifier: Modifier = Modifier) {
    val color = when (state) {
        TunnelState.RUNNING -> StatusColors.ok()
        TunnelState.FAILED -> StatusColors.crit()
        TunnelState.STOPPED, null -> StatusColors.neutral()
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(StatusSquareSize).background(color))
        MachineText(
            when (state) {
                TunnelState.RUNNING -> "RUNNING"
                TunnelState.FAILED -> "FAILED${error?.let { " — $it" } ?: ""}"
                TunnelState.STOPPED -> "STOPPED"
                null -> "NOT STARTED THIS SESSION"
            },
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Checkbox and label as one aligned, clickable row (the Android `SettingsSwitch` shape). */
@Composable
fun CheckboxRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(DesktopRadii.chip)).clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesktopSpacing.sm),
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
