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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import java.awt.Cursor
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Window
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/**
 * GNOME Files (Nautilus)-style integrated HeaderBar splitting cleanly across the slim left rail,
 * the animated drawer width, and the main content area (inline tabs + window controls).
 */
@Composable
fun DesktopIntegratedHeaderBar(
    sidebarWidth: Dp,
    sidebarCollapsed: Boolean,
    onToggleSidebar: () -> Unit,
    sidebarHeader: @Composable RowScope.() -> Unit,
    contentHeader: @Composable RowScope.() -> Unit,
    isMaximized: Boolean,
    onMinimize: () -> Unit,
    onToggleMaximize: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(42.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Far-left 48dp rail cap: drawer toggle icon.
            Box(
                modifier = Modifier.width(DesktopDims.railWidth).fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                IconAction(
                    icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                    description = if (sidebarCollapsed) "Open drawer" else "Close drawer",
                    onClick = onToggleSidebar,
                    tint = if (!sidebarCollapsed) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    size = 32.dp,
                )
            }
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            )

            // Animated sidebar header half tracking the drawer width pixel-for-pixel.
            val headerSizeAnim = tween<androidx.compose.ui.unit.IntSize>(
                durationMillis = 130,
                easing = FastOutSlowInEasing,
            )
            val headerOffsetAnim = tween<androidx.compose.ui.unit.IntOffset>(
                durationMillis = 130,
                easing = FastOutSlowInEasing,
            )
            AnimatedVisibility(
                visible = !sidebarCollapsed,
                enter = slideInHorizontally(animationSpec = headerOffsetAnim, initialOffsetX = { -it }) +
                    expandHorizontally(animationSpec = headerSizeAnim, expandFrom = Alignment.Start),
                exit = slideOutHorizontally(animationSpec = headerOffsetAnim, targetOffsetX = { -it }) +
                    shrinkHorizontally(animationSpec = headerSizeAnim, shrinkTowards = Alignment.Start),
            ) {
                Row(
                    Modifier.fillMaxHeight().clipToBounds(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .requiredWidth(sidebarWidth)
                            .fillMaxHeight()
                            .padding(start = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        content = sidebarHeader,
                    )
                    Box(
                        Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    )
                }
            }

            // Right content half: inline session tabs + draggable spacer + GNOME window controls.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    content = contentHeader,
                )
                HeaderWindowButton(
                    icon = Icons.Outlined.Remove,
                    description = "Minimize window",
                    onClick = onMinimize,
                )
                HeaderWindowButton(
                    icon = if (isMaximized) Icons.Outlined.FilterNone else Icons.Outlined.CropSquare,
                    description = if (isMaximized) "Restore window" else "Maximize window",
                    onClick = onToggleMaximize,
                )
                HeaderWindowButton(
                    icon = Icons.Outlined.Close,
                    description = "Close window",
                    onClick = onClose,
                    hoverContainer = MaterialTheme.colorScheme.errorContainer,
                )
            }
        }
    }
}

@Composable
private fun HeaderWindowButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    hoverContainer: Color? = null,
) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(hoverContainer?.copy(alpha = 0.25f) ?: MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * Wraps [DesktopIntegratedHeaderBar] in Compose's [WindowDraggableArea] so dragging empty
 * headerbar space moves the undecorated window, and double-clicking maximizes/restores it.
 */
@Composable
fun WindowScope.DesktopWindowHeaderWrapper(
    onToggleMaximize: () -> Unit,
    content: @Composable () -> Unit,
) {
    WindowDraggableArea(
        modifier = Modifier.combinedClickable(
            interactionSource = null,
            indication = null,
            onClick = {},
            onDoubleClick = onToggleMaximize,
        ),
    ) {
        content()
    }
}

/**
 * Invisible edge (5dp) and corner (10dp) resize handles for undecorated AWT windows, active
 * only when the window is floating (`enabled = true`).
 */
@Composable
fun DesktopUndecoratedResizeOverlay(
    window: Window?,
    enabled: Boolean,
) {
    if (!enabled || window == null) return
    val edge = 5.dp
    val corner = 10.dp
    Box(Modifier.fillMaxSize()) {
        ResizeEdgeZone(window, left = true, right = false, top = false, bottom = false, Modifier.align(Alignment.CenterStart).width(edge).fillMaxHeight(), Cursor.W_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = false, right = true, top = false, bottom = false, Modifier.align(Alignment.CenterEnd).width(edge).fillMaxHeight(), Cursor.E_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = false, right = false, top = true, bottom = false, Modifier.align(Alignment.TopCenter).fillMaxWidth().height(edge), Cursor.N_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = false, right = false, top = false, bottom = true, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(edge), Cursor.S_RESIZE_CURSOR)

        ResizeEdgeZone(window, left = true, right = false, top = true, bottom = false, Modifier.align(Alignment.TopStart).size(corner), Cursor.NW_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = false, right = true, top = true, bottom = false, Modifier.align(Alignment.TopEnd).size(corner), Cursor.NE_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = true, right = false, top = false, bottom = true, Modifier.align(Alignment.BottomStart).size(corner), Cursor.SW_RESIZE_CURSOR)
        ResizeEdgeZone(window, left = false, right = true, top = false, bottom = true, Modifier.align(Alignment.BottomEnd).size(corner), Cursor.SE_RESIZE_CURSOR)
    }
}

@Composable
private fun ResizeEdgeZone(
    window: Window,
    left: Boolean,
    right: Boolean,
    top: Boolean,
    bottom: Boolean,
    modifier: Modifier,
    cursorType: Int,
) {
    var startBounds by remember { mutableStateOf<Rectangle?>(null) }
    var startPointerX by remember { mutableStateOf(0) }
    var startPointerY by remember { mutableStateOf(0) }

    Box(
        modifier = modifier
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(cursorType)))
            .pointerInput(window, left, right, top, bottom) {
                detectDragGestures(
                    onDragStart = {
                        val pt = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return@detectDragGestures
                        startBounds = window.bounds
                        startPointerX = pt.x
                        startPointerY = pt.y
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val initial = startBounds ?: return@detectDragGestures
                        val pt = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return@detectDragGestures
                        val dx = pt.x - startPointerX
                        val dy = pt.y - startPointerY
                        val minW = DesktopDims.MIN_WINDOW_WIDTH_PX
                        val minH = DesktopDims.MIN_WINDOW_HEIGHT_PX
                        var x = initial.x
                        var y = initial.y
                        var w = initial.width
                        var h = initial.height
                        if (left) {
                            val newW = (initial.width - dx).coerceAtLeast(minW)
                            x = initial.x + (initial.width - newW)
                            w = newW
                        } else if (right) {
                            w = (initial.width + dx).coerceAtLeast(minW)
                        }
                        if (top) {
                            val newH = (initial.height - dy).coerceAtLeast(minH)
                            y = initial.y + (initial.height - newH)
                            h = newH
                        } else if (bottom) {
                            h = (initial.height + dy).coerceAtLeast(minH)
                        }
                        window.setBounds(x, y, w, h)
                    },
                    onDragEnd = { startBounds = null },
                    onDragCancel = { startBounds = null },
                )
            },
    )
}

/**
 * Best-effort X11 `_GTK_THEME_VARIANT` hint for System Titlebar mode so Mutter renders a dark
 * window frame when dark theme is active. Silently no-ops outside X11 or when `xprop` is absent.
 */
fun applyGtkTitlebarTheme(dark: Boolean) {
    val xprop = Paths.get("/usr/bin/xprop")
    if (!Files.isExecutable(xprop)) return
    val variant = if (dark) "dark" else "light"
    val myPid = ProcessHandle.current().pid().toString()
    val worker = Thread({
        runCatching {
            val listProc = ProcessBuilder(xprop.toString(), "-root", "_NET_CLIENT_LIST").start()
            val listOut = listProc.inputStream.bufferedReader().readText()
            listProc.waitFor(2, TimeUnit.SECONDS)
            val ids = Regex("0x[0-9a-fA-F]+").findAll(listOut).map { it.value }.toList()
            for (wid in ids) {
                val pidProc = ProcessBuilder(xprop.toString(), "-id", wid, "_NET_WM_PID").start()
                val pidOut = pidProc.inputStream.bufferedReader().readText()
                pidProc.waitFor(1, TimeUnit.SECONDS)
                if (pidOut.contains("= $myPid")) {
                    val setProc = ProcessBuilder(
                        xprop.toString(), "-id", wid,
                        "-f", "_GTK_THEME_VARIANT", "8u",
                        "-set", "_GTK_THEME_VARIANT", variant,
                    ).start()
                    setProc.waitFor(1, TimeUnit.SECONDS)
                }
            }
        }
    }, "shellsurge-gtk-theme").apply { isDaemon = true }
    worker.start()
}
