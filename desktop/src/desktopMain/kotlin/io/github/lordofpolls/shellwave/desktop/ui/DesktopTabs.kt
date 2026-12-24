@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.warn
import io.github.lordofpolls.shellwave.ui.design.Wordmark

/** A tab as the strip sees it. The strip observes [session] itself so status stays live. */
class StripTab(
    val id: Long,
    val label: String,
    val session: DesktopSshSession,
    val needsAttention: Boolean = false,
    val tmuxBadge: String? = null,
)

/**
 * Desktop equivalent of Android's `SessionChipRail`: one tab per session with a status square, a
 * split-pane toggle and a close button, plus a trailing "+" action. Overflowing tabs scroll
 * horizontally, so any number of sessions stays reachable at any window width.
 */
@Composable
fun DesktopTabStrip(
    tabs: List<StripTab>,
    selectedId: Long?,
    splitId: Long?,
    onSelect: (Long) -> Unit,
    onToggleSplit: (Long) -> Unit,
    onClose: (Long) -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier = Modifier,
    showBottomDivider: Boolean = true,
    transparentContainer: Boolean = false,
) {
    Surface(
        modifier.fillMaxWidth(),
        color = if (transparentContainer) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(DesktopDims.tabHeight).padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        key(tab.id) {
                            SessionTab(
                                tab = tab,
                                selected = tab.id == selectedId,
                                split = tab.id == splitId,
                                onSelect = { onSelect(tab.id) },
                                onToggleSplit = { onToggleSplit(tab.id) },
                                onClose = { onClose(tab.id) },
                            )
                        }
                    }
                }
                IconAction(Icons.Outlined.Add, "New host (Ctrl+Shift+T)", onNewTab)
            }
            if (showBottomDivider) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun SessionTab(
    tab: StripTab,
    selected: Boolean,
    split: Boolean,
    onSelect: () -> Unit,
    onToggleSplit: () -> Unit,
    onClose: () -> Unit,
) {
    val status by tab.session.status.collectAsState()
    val sessionNeedsAttention by tab.session.needsAttention.collectAsState()
    val needsAttention = tab.needsAttention || sessionNeedsAttention
    val container = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(topStart = DesktopRadii.chip, topEnd = DesktopRadii.chip),
        color = container,
    ) {
        // The strip scrolls horizontally, so a tab is measured with unbounded width and a child
        // `fillMaxWidth()` would collapse to zero. Draw the indicator from the tab's own bounds.
        val indicator = MaterialTheme.colorScheme.primary
        Box(
            Modifier.drawBehind {
                if (selected) {
                    val thickness = 2.dp.toPx()
                    drawRect(indicator, topLeft = Offset(0f, size.height - thickness), size = Size(size.width, thickness))
                }
            },
        ) {
            Row(
                Modifier.height(DesktopDims.tabHeight - 4.dp).padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SessionStatusSquare(status)
                MachineText(
                    tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp),
                )
                if (needsAttention && !selected) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .semantics { contentDescription = "Needs attention" },
                    )
                }
                IconAction(
                    Icons.Outlined.VerticalSplit,
                    if (split) "Close split pane" else "Open in split pane",
                    onToggleSplit,
                    tint = if (split) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 26.dp,
                )
                IconAction(Icons.Outlined.Close, "Close session (Ctrl+Shift+W)", onClose, size = 26.dp)
            }
        }
    }
}

/**
 * Slim bar above a terminal: which host it is, its status, and the two per-session file actions
 * that used to be full-width text buttons.
 */
@Composable
fun TerminalToolbar(
    label: String,
    status: DesktopSshSession.Status,
    onEditRemoteFile: () -> Unit,
    onBrowseFiles: () -> Unit,
    bellVisible: Boolean = false,
    agentPaneOpen: Boolean = false,
    onToggleAgentPane: (() -> Unit)? = null,
    onToggleSearch: (() -> Unit)? = null,
    onOpenLinks: (() -> Unit)? = null,
    onOpenListeningPorts: (() -> Unit)? = null,
    onOpenTmux: (() -> Unit)? = null,
    onOpenGitDiff: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(DesktopDims.toolbarHeight).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MachineText(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (bellVisible) {
                    // The engine's bell, in the warn status token; VIBRATE mode flashes this chip.
                    MachineText(
                        "BEL",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusColors.warn(),
                    )
                }
                SessionStatusMarker(status)
                Box(Modifier.weight(1f))
                if (onToggleSearch != null) {
                    IconAction(Icons.Outlined.Search, "Search terminal (Ctrl+Shift+F)", onToggleSearch)
                }
                if (onOpenLinks != null) {
                    IconAction(Icons.Outlined.Link, "Links in session", onOpenLinks)
                }
                if (onOpenListeningPorts != null) {
                    IconAction(Icons.Outlined.Router, "Listening ports", onOpenListeningPorts)
                }
                if (onOpenTmux != null) {
                    IconAction(Icons.AutoMirrored.Outlined.ViewQuilt, "tmux windows & panes", onOpenTmux)
                }
                if (onOpenGitDiff != null) {
                    IconAction(Icons.Outlined.Code, "Git diff", onOpenGitDiff)
                }
                if (onToggleAgentPane != null) {
                    IconAction(
                        Icons.Outlined.SmartToy,
                        if (agentPaneOpen) "Close Agent pane (Ctrl+Shift+R)" else "Open Agent pane (Ctrl+Shift+R)",
                        onToggleAgentPane,
                        tint = if (agentPaneOpen) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                IconAction(Icons.Outlined.Description, "Open remote file…", onEditRemoteFile)
                IconAction(Icons.Outlined.Folder, "Browse files…", onBrowseFiles)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }
    }
}

/** Shown in the content area while no session is open. */
@Composable
fun WelcomePane(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Wordmark()
            Text(
                "Pick a host in the sidebar and press Connect to open a terminal.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
