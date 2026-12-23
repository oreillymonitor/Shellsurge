@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import java.awt.Cursor

/**
 * The five top-level destinations, identical to Android's `AppDestination` (same order, labels
 * and icons) so muscle memory carries across. Desktop windows render them inside a slim 48dp
 * single-column icon rail that opens/closes the slide-out drawer.
 */
enum class DesktopDestination(val label: String, val icon: ImageVector) {
    HOSTS("Hosts", Icons.Outlined.Dns),
    SESSIONS("Sessions", Icons.Outlined.Terminal),
    SCRIPTS("Scripts", Icons.Outlined.Code),
    KEYS("Keys", Icons.Outlined.VpnKey),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

/**
 * Window shell: `[slim rail] | [animated drawer] ┃ [content]`.
 *
 * Responsive rules:
 * - the sidebar drawer is user-resizable by dragging the handle, clamped to
 *   [DesktopDims.sidebarMin]..[DesktopDims.sidebarMax] and never more than half the window;
 * - clicking the drawer icon at the top of the rail slides the drawer smoothly back into the
 *   slim [DesktopDims.railWidth] single column (or opens it again);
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
    showRailDrawerToggle: Boolean = true,
    topHeaderBar: (@Composable (sidebarWidth: Dp, sidebarCollapsed: Boolean) -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxSidebar = maxOf(
            DesktopDims.sidebarMin,
            minOf(DesktopDims.sidebarMax, maxWidth * DesktopDims.SIDEBAR_MAX_FRACTION),
        )
        var requestedDp by remember { mutableStateOf(initialSidebarWidthDp.toFloat()) }
        val sidebarWidth: Dp = requestedDp.dp.coerceIn(DesktopDims.sidebarMin, maxSidebar)
        val density = LocalDensity.current

        Column(Modifier.fillMaxSize()) {
            if (topHeaderBar != null) {
                topHeaderBar(sidebarWidth, sidebarCollapsed)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                ActivityRail(
                    selected = selected,
                    onSelect = onSelect,
                    sessionCount = sessionCount,
                    sidebarCollapsed = sidebarCollapsed,
                    onToggleSidebar = onToggleSidebar,
                    showDrawerToggle = showRailDrawerToggle,
                )
                val drawerSizeAnim = tween<androidx.compose.ui.unit.IntSize>(
                    durationMillis = 130,
                    easing = FastOutSlowInEasing,
                )
                val drawerOffsetAnim = tween<androidx.compose.ui.unit.IntOffset>(
                    durationMillis = 130,
                    easing = FastOutSlowInEasing,
                )
                AnimatedVisibility(
                    visible = !sidebarCollapsed,
                    enter = slideInHorizontally(animationSpec = drawerOffsetAnim, initialOffsetX = { -it }) +
                        expandHorizontally(animationSpec = drawerSizeAnim, expandFrom = Alignment.Start),
                    exit = slideOutHorizontally(animationSpec = drawerOffsetAnim, targetOffsetX = { -it }) +
                        shrinkHorizontally(animationSpec = drawerSizeAnim, shrinkTowards = Alignment.Start),
                ) {
                    Row(Modifier.fillMaxHeight().clipToBounds()) {
                        Surface(
                            modifier = Modifier.requiredWidth(sidebarWidth).fillMaxHeight(),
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
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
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
    showDrawerToggle: Boolean,
) {
    Row(Modifier.width(DesktopDims.railWidth).fillMaxHeight()) {
        Surface(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.fillMaxHeight().padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showDrawerToggle) {
                    IconAction(
                        icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                        description = if (sidebarCollapsed) "Open drawer" else "Close drawer",
                        onClick = onToggleSidebar,
                        tint = if (!sidebarCollapsed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        size = 36.dp,
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
                DesktopDestination.entries.forEach { destination ->
                    val isSelected = destination == selected
                    RailIconButton(
                        destination = destination,
                        selected = isSelected,
                        drawerOpen = !sidebarCollapsed,
                        badgeCount = if (destination == DesktopDestination.SESSIONS) sessionCount else 0,
                        onClick = { onSelect(destination) },
                    )
                }
            }
        }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        )
    }
}

@Composable
private fun RailIconButton(
    destination: DesktopDestination,
    selected: Boolean,
    drawerOpen: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
) {
    val containerColor = when {
        selected && drawerOpen -> MaterialTheme.colorScheme.primaryContainer
        selected -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> Color.Transparent
    }
    val contentColor = when {
        selected && drawerOpen -> MaterialTheme.colorScheme.onPrimaryContainer
        selected -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    TooltipArea(
        tooltip = {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 4.dp,
            ) {
                Text(
                    destination.label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
        delayMillis = 400,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(12.dp, 0.dp)),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(DesktopRadii.chip))
                .background(containerColor)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = destination.label },
            contentAlignment = Alignment.Center,
        ) {
            if (selected && drawerOpen) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .size(width = 2.dp, height = 18.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            if (badgeCount > 0) {
                BadgedBox(badge = { Badge { Text(badgeCount.toString()) } }) {
                    Icon(
                        destination.icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(DesktopDims.iconGlyph),
                    )
                }
            } else {
                Icon(
                    destination.icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(DesktopDims.iconGlyph),
                )
            }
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
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(lineColor))
    }
}
