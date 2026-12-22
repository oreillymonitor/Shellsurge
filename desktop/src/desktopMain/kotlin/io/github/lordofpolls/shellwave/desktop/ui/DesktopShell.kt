@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import java.awt.Cursor

/**
 * The five top-level destinations, identical to Android's `AppDestination` (same order, labels
 * and icons) so muscle memory carries across. Desktop windows are always wider than the 600dp
 * breakpoint, so they render as the navigation *rail* variant, never a bottom bar.
 */
enum class DesktopDestination(val label: String, val icon: ImageVector) {
    HOSTS("Hosts", Icons.Outlined.Dns),
    SESSIONS("Sessions", Icons.Outlined.Terminal),
    SCRIPTS("Scripts", Icons.Outlined.Code),
    KEYS("Keys", Icons.Outlined.VpnKey),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

/**
 * Window shell: `[rail] | [sidebar] ┃ [content]`.
 *
 * Responsive rules:
 * - the sidebar is user-resizable by dragging the handle, clamped to
 *   [DesktopDims.sidebarMin]..[DesktopDims.sidebarMax] and never more than half the window;
 * - the sidebar can be hidden entirely with the rail's menu button, leaving the content full-width;
 * - the content pane takes all remaining width (`weight(1f)`), so terminals reflow on resize.
 *
 * [sidebar] and [content] are slots: this composable owns layout only, never application state.
 */
@Composable
fun DesktopShell(
    selected: DesktopDestination,
    onSelect: (DesktopDestination) -> Unit,
    sessionCount: Int,
    sidebarCollapsed: Boolean,
    onToggleSidebar: () -> Unit,
    initialSidebarWidthDp: Int,
    onSidebarWidthCommitted: (Int) -> Unit,
    sidebar: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxSidebar = maxOf(
            DesktopDims.sidebarMin,
            minOf(DesktopDims.sidebarMax, maxWidth * DesktopDims.SIDEBAR_MAX_FRACTION),
        )
        var requestedDp by remember { mutableStateOf(initialSidebarWidthDp.toFloat()) }
        val sidebarWidth: Dp = requestedDp.dp.coerceIn(DesktopDims.sidebarMin, maxSidebar)
        val density = LocalDensity.current

        Row(Modifier.fillMaxSize()) {
            ActivityRail(
                selected = selected,
                onSelect = onSelect,
                sessionCount = sessionCount,
                sidebarCollapsed = sidebarCollapsed,
                onToggleSidebar = onToggleSidebar,
            )
            if (!sidebarCollapsed) {
                Surface(
                    modifier = Modifier.width(sidebarWidth).fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) { sidebar() }
                ResizeHandle(
                    onDragDeltaPx = { deltaPx ->
                        val next = requestedDp + deltaPx / density.density
                        requestedDp = next.coerceIn(DesktopDims.sidebarMin.value, maxSidebar.value)
                    },
                    onDragFinished = { onSidebarWidthCommitted(requestedDp.toInt()) },
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    }
}

@Composable
private fun ActivityRail(
    selected: DesktopDestination,
    onSelect: (DesktopDestination) -> Unit,
    sessionCount: Int,
    sidebarCollapsed: Boolean,
    onToggleSidebar: () -> Unit,
) {
    NavigationRail(
        modifier = Modifier.fillMaxHeight(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        header = {
            IconAction(
                icon = Icons.Outlined.Menu,
                description = if (sidebarCollapsed) "Show sidebar" else "Hide sidebar",
                onClick = onToggleSidebar,
            )
        },
    ) {
        DesktopDestination.entries.forEach { destination ->
            NavigationRailItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = {
                    if (destination == DesktopDestination.SESSIONS && sessionCount > 0) {
                        BadgedBox(badge = { Badge { Text(sessionCount.toString()) } }) {
                            Icon(destination.icon, contentDescription = null)
                        }
                    } else {
                        Icon(destination.icon, contentDescription = null)
                    }
                },
                label = { Text(destination.label) },
                alwaysShowLabel = true,
            )
        }
    }
}

/** 1dp divider with a wider invisible hit area and the AWT east/west resize cursor. */
@Composable
private fun ResizeHandle(onDragDeltaPx: (Float) -> Unit, onDragFinished: () -> Unit) {
    val dragState = rememberDraggableState { onDragDeltaPx(it) }
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier
            .width(DesktopDims.resizeHandle)
            .fillMaxHeight()
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStopped = { onDragFinished() },
            ),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(lineColor))
    }
}
