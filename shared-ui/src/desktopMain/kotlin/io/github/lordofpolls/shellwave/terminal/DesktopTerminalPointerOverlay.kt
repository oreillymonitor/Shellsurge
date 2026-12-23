package io.github.lordofpolls.shellwave.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import kotlinx.coroutines.launch
import java.awt.Cursor
import kotlin.math.max

/**
 * Resolves the target URL to open externally for [link]. Never uses `displayLabel` (which is the
 * visible OSC 8 label text, not the URI target). Returns null for remote filesystem paths.
 */
internal fun resolveOpenableUrl(link: TerminalLink): String? = when (link.type) {
    LinkType.URL -> link.text.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }
    LinkType.IP -> "http://${link.text}"
    LinkType.PATH -> null
}

internal fun visibleLinkAt(links: List<TerminalLink>, row: Int, col: Int): TerminalLink? =
    links.firstOrNull { link ->
        link.spans.any { span -> span.row == row && col in span.startCol..span.endCol }
    }

internal fun shouldActivateLinkOnClick(link: TerminalLink?, ctrlOrMeta: Boolean): Boolean =
    link != null && (ctrlOrMeta || link.type == LinkType.URL)

/**
 * Desktop pointer & visual overlay for terminal sessions:
 * - Subtle URL underlines (brightened with hand cursor on hover)
 * - Search match row highlights
 * - Selection highlight using the active scheme's [selectionColor]
 * - Drag selection (PRIMARY on release; bare click clears selection)
 * - Double-click word / triple-click line selection
 * - Middle-click PRIMARY paste
 * - Plain click on URLs / OSC 8 links (and Ctrl+click on URLs, IPs, or file paths)
 * - Right-click context menu (Copy / Paste / Smart Link Open / Path actions / Search)
 * - Scroll wheel routing (SGR/legacy mouse reports vs local scrollback)
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopTerminalPointerOverlay(
    emulatorProvider: () -> TerminalEmulator?,
    fontWidthPx: Float,
    lineHeightPx: Float,
    clipboard: PlatformClipboard,
    linkOpener: PlatformLinkOpener,
    osc8Links: () -> List<Osc8Hyperlink>,
    mouseMode: () -> TerminalMouseModeState,
    onPasteText: (String) -> Unit,
    onMouseBytes: (ByteArray) -> Unit,
    onScrollRows: (deltaRows: Int) -> Unit,
    onActivate: () -> Unit = {},
    onSearchWord: ((String) -> Unit)? = null,
    topRowProvider: () -> Int = { 0 },
    selectionColor: Int = 0x662196F3,
    visibleLinks: List<TerminalLink> = emptyList(),
    searchMatches: List<TerminalMatch> = emptyList(),
    activeSearchMatchIndex: Int = -1,
    onLinkClick: ((TerminalLink) -> Unit)? = null,
    onLinkAction: ((TerminalLink) -> Unit)? = null,
    isTailscaleUrl: ((String) -> Boolean)? = null,
    onEditRemotePath: ((TerminalLink) -> Unit)? = null,
    onAskAgentAboutPath: ((TerminalLink) -> Unit)? = null,
    resetKey: Any? = null,
    modifier: Modifier = Modifier,
) {
    var selection by remember(resetKey) { mutableStateOf<TerminalSelection?>(null) }
    var menuOffset by remember(resetKey) { mutableStateOf<Offset?>(null) }
    var menuLink by remember(resetKey) { mutableStateOf<TerminalLink?>(null) }
    var hoveredLink by remember(resetKey) { mutableStateOf<TerminalLink?>(null) }
    val currentEmulatorProvider by rememberUpdatedState(emulatorProvider)
    val currentTopRowProvider by rememberUpdatedState(topRowProvider)
    val currentOsc8Links by rememberUpdatedState(osc8Links)
    val currentMouseMode by rememberUpdatedState(mouseMode)
    val currentVisibleLinks by rememberUpdatedState(visibleLinks)
    val currentOnPasteText by rememberUpdatedState(onPasteText)
    val currentOnMouseBytes by rememberUpdatedState(onMouseBytes)
    val currentOnScrollRows by rememberUpdatedState(onScrollRows)
    val currentOnActivate by rememberUpdatedState(onActivate)
    val currentOnLinkClick by rememberUpdatedState(onLinkClick)
    val currentLinkOpener by rememberUpdatedState(linkOpener)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val primaryColor = MaterialTheme.colorScheme.primary

    fun cellAt(emulator: TerminalEmulator, pos: Offset): Pair<Int, Int> {
        val col = (if (fontWidthPx > 0f) (pos.x / fontWidthPx).toInt() else 0)
            .coerceIn(0, (emulator.mColumns - 1).coerceAtLeast(0))
        val rowOnScreen = (if (lineHeightPx > 0f) (pos.y / lineHeightPx).toInt() else 0)
            .coerceIn(0, (emulator.mRows - 1).coerceAtLeast(0))
        val top = currentTopRowProvider().coerceAtLeast(-(emulator.screen?.activeTranscriptRows ?: 0))
        return col to (top + rowOnScreen)
    }

    fun selectedText(emulator: TerminalEmulator, sel: TerminalSelection): String {
        val n = sel.normalized()
        return emulator.getSelectedText(n.startCol, n.startRow, n.endCol, n.endRow)
    }

    fun triggerLink(link: TerminalLink) {
        val handler = currentOnLinkClick
        if (handler != null) {
            handler(link)
        } else {
            val url = resolveOpenableUrl(link)
            if (url != null) {
                scope.launch { currentLinkOpener.openExternalUrl(url) }
            }
        }
    }

    val hoverIcon = if (hoveredLink != null) {
        PointerIcon(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR))
    } else {
        PointerIcon.Default
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerHoverIcon(hoverIcon)
            .pointerInput(resetKey, fontWidthPx, lineHeightPx) {
                var anchor: Pair<Int, Int>? = null
                var selecting = false
                var selectionMoved = false
                var lastPressTimeMs = 0L
                var lastPressCell: Pair<Int, Int>? = null
                var clickCount = 0
                var lastHoverCell: Pair<Int, Int>? = null
                var lastHoverCtrl = false
                // A primary press forwarded to a mouse-tracking app, so Release sends the
                // matching report instead of running selection/link handling.
                var mousePressActive = false
                var mousePressButton = 0
                var lastMouseCell: Pair<Int, Int>? = null

                fun screenCell(emulator: TerminalEmulator, pos: Offset): Triple<Int, Int, Int> {
                    val (col, row) = cellAt(emulator, pos)
                    val top = currentTopRowProvider()
                        .coerceAtLeast(-(emulator.screen?.activeTranscriptRows ?: 0))
                    val screenRow = (row - top + 1).coerceIn(1, emulator.mRows.coerceAtLeast(1))
                    return Triple(col + 1, screenRow, row)
                }

                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull() ?: continue
                        val emulator = currentEmulatorProvider() ?: continue
                        val pos = change.position

                        when (event.type) {
                            PointerEventType.Exit -> {
                                hoveredLink = null
                                lastHoverCell = null
                                lastHoverCtrl = false
                            }

                            PointerEventType.Scroll -> {
                                val deltaY = change.scrollDelta.y
                                if (deltaY != 0f) {
                                    change.consume()
                                    val (col, row) = cellAt(emulator, pos)
                                    val top = currentTopRowProvider()
                                        .coerceAtLeast(-(emulator.screen?.activeTranscriptRows ?: 0))
                                    val screenRow = (row - top + 1).coerceAtLeast(1)
                                    val mode = currentMouseMode()
                                    if (mode.isMouseTrackingActive && !mode.altScrollMode) {
                                        val button = if (deltaY < 0) 64 else 65
                                        currentOnMouseBytes(mouseReport(mode, button, col + 1, screenRow, pressed = true))
                                    } else {
                                        currentOnScrollRows(if (deltaY < 0) -3 else 3)
                                    }
                                }
                            }

                            PointerEventType.Press -> {
                                currentOnActivate()
                                val cell = cellAt(emulator, pos)
                                val (col, row) = cell
                                when {
                                    event.buttons.isSecondaryPressed -> {
                                        change.consume()
                                        val sel = selection
                                        val inSelection = sel != null && run {
                                            val n = sel.normalized()
                                            row in n.startRow..n.endRow &&
                                                (row != n.startRow || col >= n.startCol) &&
                                                (row != n.endRow || col <= n.endCol)
                                        }
                                        if (!inSelection) {
                                            selection = wordSelectionAt(emulator, col, row)
                                        }
                                        menuLink = visibleLinkAt(currentVisibleLinks, row, col)
                                            ?: linkAt(emulator, row, col, currentOsc8Links())
                                        menuOffset = pos
                                    }

                                    event.button == PointerButton.Tertiary -> {
                                        change.consume()
                                        clipboard.pastePrimarySelection()?.let(currentOnPasteText)
                                    }

                                    event.buttons.isPrimaryPressed -> {
                                        val ctrlClick = event.keyboardModifiers.isCtrlPressed ||
                                            event.keyboardModifiers.isMetaPressed
                                        if (ctrlClick) {
                                            change.consume()
                                            val link = visibleLinkAt(currentVisibleLinks, row, col)
                                                ?: linkAt(emulator, row, col, currentOsc8Links())
                                            if (shouldActivateLinkOnClick(link, ctrlOrMeta = true)) {
                                                triggerLink(link!!)
                                            }
                                            continue
                                        }
                                        // Mouse-tracking apps (tmux, opencode, htop…) own clicks;
                                        // Shift is the standard escape hatch for text selection.
                                        val mode = currentMouseMode()
                                        if (mode.isMouseTrackingActive && !event.keyboardModifiers.isShiftPressed) {
                                            val link = visibleLinkAt(currentVisibleLinks, row, col)
                                                ?: linkAt(emulator, row, col, currentOsc8Links())
                                            if (!shouldActivateLinkOnClick(link, ctrlOrMeta = false)) {
                                                change.consume()
                                                menuOffset = null
                                                val (mouseCol, mouseRow, _) = screenCell(emulator, pos)
                                                mousePressButton = mouseButtonCode(0, event.keyboardModifiers)
                                                currentOnMouseBytes(
                                                    mouseReport(mode, mousePressButton, mouseCol, mouseRow, pressed = true)
                                                )
                                                mousePressActive = true
                                                lastMouseCell = cell
                                                continue
                                            }
                                        }
                                        change.consume()
                                        menuOffset = null
                                        val now = System.currentTimeMillis()
                                        clickCount = if (
                                            cell == lastPressCell && now - lastPressTimeMs in 1..450
                                        ) {
                                            clickCount + 1
                                        } else {
                                            1
                                        }
                                        lastPressTimeMs = now
                                        lastPressCell = cell
                                        anchor = cell
                                        selecting = true
                                        selectionMoved = false
                                        selection = when (clickCount) {
                                            2 -> wordSelectionAt(emulator, col, row).also { selecting = false }
                                            else -> if (clickCount >= 3) {
                                                clickCount = 0
                                                selecting = false
                                                TerminalSelection(0, row, emulator.mColumns - 1, row)
                                            } else {
                                                null
                                            }
                                        }
                                    }
                                }
                            }

                            PointerEventType.Move -> {
                                val mode = currentMouseMode()
                                if (mousePressActive && event.buttons.isPrimaryPressed &&
                                    (mode.activeTrackingMode == 1002 || mode.activeTrackingMode == 1003)
                                ) {
                                    val cell = cellAt(emulator, pos)
                                    if (cell != lastMouseCell) {
                                        change.consume()
                                        val (mouseCol, mouseRow, _) = screenCell(emulator, pos)
                                        currentOnMouseBytes(
                                            mouseReport(mode, mousePressButton + 32, mouseCol, mouseRow, pressed = true)
                                        )
                                        lastMouseCell = cell
                                    }
                                    continue
                                }
                                if (selecting && event.buttons.isPrimaryPressed) {
                                    val a = anchor ?: continue
                                    val (col, row) = cellAt(emulator, pos)
                                    val snappedCol = validColumn(emulator, row, col)
                                    if (snappedCol != a.first || row != a.second) selectionMoved = true
                                    if (selectionMoved) {
                                        selection = TerminalSelection(a.first, a.second, snappedCol, row)
                                    }
                                } else {
                                    val cell = cellAt(emulator, pos)
                                    val (col, row) = cell
                                    val ctrlDown = event.keyboardModifiers.isCtrlPressed ||
                                        event.keyboardModifiers.isMetaPressed
                                    val fastHit = visibleLinkAt(currentVisibleLinks, row, col)
                                    if (fastHit != null) {
                                        hoveredLink = fastHit
                                    } else if (ctrlDown) {
                                        if (cell != lastHoverCell || !lastHoverCtrl) {
                                            hoveredLink = linkAt(emulator, row, col, currentOsc8Links())
                                        }
                                    } else {
                                        hoveredLink = null
                                    }
                                    lastHoverCell = cell
                                    lastHoverCtrl = ctrlDown
                                }
                            }

                            PointerEventType.Release -> {
                                if (mousePressActive) {
                                    mousePressActive = false
                                    change.consume()
                                    val (mouseCol, mouseRow, _) = screenCell(emulator, pos)
                                    currentOnMouseBytes(
                                        mouseReport(currentMouseMode(), mousePressButton, mouseCol, mouseRow, pressed = false)
                                    )
                                    lastMouseCell = null
                                    continue
                                }
                                if (selecting) {
                                    selecting = false
                                    if (selectionMoved) {
                                        // X11 convention: a drag selection becomes PRIMARY immediately.
                                        selection?.let { sel ->
                                            val text = selectedText(emulator, sel)
                                            if (text.isNotBlank()) clipboard.copyPrimarySelection(text.trimEnd())
                                        }
                                    } else {
                                        // Bare click clears selection and opens URL / OSC 8 links directly.
                                        selection = null
                                        if (clickCount == 1) {
                                            val releaseCell = cellAt(emulator, pos)
                                            if (anchor == null || releaseCell == anchor) {
                                                val link = visibleLinkAt(currentVisibleLinks, releaseCell.second, releaseCell.first)
                                                    ?: linkAt(emulator, releaseCell.second, releaseCell.first, currentOsc8Links())
                                                if (shouldActivateLinkOnClick(link, ctrlOrMeta = false)) {
                                                    triggerLink(link!!)
                                                }
                                            }
                                        }
                                    }
                                    selectionMoved = false
                                    anchor = null
                                }
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val emu = currentEmulatorProvider() ?: return@Canvas
            val transcriptRows = emu.screen?.activeTranscriptRows ?: 0
            val top = currentTopRowProvider().coerceAtLeast(-transcriptRows)

            // 1. Subtle URL underlines matching Android TerminalCanvas (brightens on hover).
            if (visibleLinks.isNotEmpty()) {
                val fg = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND]
                val baseUnderline = Color(fg).copy(alpha = 0.45f)
                val baseStroke = max(1f, lineHeightPx * 0.06f)
                for (link in visibleLinks) {
                    if (link.type != LinkType.URL) continue
                    val isHovered = hoveredLink != null && hoveredLink?.text == link.text && hoveredLink?.row == link.row
                    val color = if (isHovered) primaryColor.copy(alpha = 0.95f) else baseUnderline
                    val stroke = if (isHovered) max(1.5f, baseStroke * 1.4f) else baseStroke
                    for (span in link.spans) {
                        val screenRow = span.row - top
                        if (screenRow !in 0 until emu.mRows) continue
                        val y = (screenRow + 1) * lineHeightPx - stroke
                        val startX = span.startCol * fontWidthPx
                        val endX = (span.endCol + 1) * fontWidthPx
                        if (endX > startX) {
                            drawLine(
                                color = color,
                                start = Offset(startX, y),
                                end = Offset(endX, y),
                                strokeWidth = stroke,
                            )
                        }
                    }
                }
            }

            // 2. Search match row highlights.
            if (searchMatches.isNotEmpty()) {
                val matchFill = Color(0x44FFB300)
                val activeFill = Color(0x88FF8F00)
                searchMatches.forEachIndexed { idx, match ->
                    val extRow = -transcriptRows + match.row
                    val screenRow = extRow - top
                    if (screenRow in 0 until emu.mRows) {
                        drawRect(
                            color = if (idx == activeSearchMatchIndex) activeFill else matchFill,
                            topLeft = Offset(0f, screenRow * lineHeightPx),
                            size = Size(emu.mColumns * fontWidthPx, lineHeightPx),
                        )
                    }
                }
            }

            // 3. Selection highlight using the active scheme's selection color.
            val sel = selection?.normalized() ?: return@Canvas
            val highlight = Color(selectionColor)
            for (row in sel.startRow..sel.endRow) {
                val screenRow = row - top
                if (screenRow !in 0 until emu.mRows) continue
                val fromCol = if (row == sel.startRow) sel.startCol else 0
                val toCol = if (row == sel.endRow) sel.endCol else emu.mColumns - 1
                drawRect(
                    color = highlight,
                    topLeft = Offset(fromCol * fontWidthPx, screenRow * lineHeightPx),
                    size = Size((toCol - fromCol + 1) * fontWidthPx, lineHeightPx),
                )
            }
        }

        val menuPos = menuOffset
        if (menuPos != null) {
            Box(Modifier.offset { IntOffset(menuPos.x.toInt(), menuPos.y.toInt()) }.wrapContentSize(unbounded = true)) {
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = { menuOffset = null },
                ) {
                    val emu = emulatorProvider()
                    val selText = if (emu != null && selection != null) {
                        selectedText(emu, selection!!).trimEnd()
                    } else {
                        ""
                    }
                    DropdownMenuItem(
                        text = { Text("Copy") },
                        enabled = selText.isNotEmpty(),
                        onClick = {
                            clipboard.copyText("terminal", selText)
                            clipboard.copyPrimarySelection(selText)
                            menuOffset = null
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Paste") },
                        onClick = {
                            (clipboard.pasteText() ?: clipboard.pastePrimarySelection())?.let(onPasteText)
                            menuOffset = null
                        },
                    )
                    menuLink?.let { link ->
                        when (link.type) {
                            LinkType.PATH -> {
                                if (onEditRemotePath != null) {
                                    DropdownMenuItem(
                                        text = { Text("Edit Remote File") },
                                        onClick = {
                                            onEditRemotePath(link)
                                            menuOffset = null
                                        },
                                    )
                                }
                                if (onAskAgentAboutPath != null) {
                                    DropdownMenuItem(
                                        text = { Text("Ask Agent About Path") },
                                        onClick = {
                                            onAskAgentAboutPath(link)
                                            menuOffset = null
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Copy Path") },
                                    onClick = {
                                        clipboard.copyText("path", link.text)
                                        menuOffset = null
                                    },
                                )
                            }
                            LinkType.URL, LinkType.IP -> {
                                val openUrl = resolveOpenableUrl(link)
                                val label = when {
                                    link.type == LinkType.URL && isTailscaleUrl?.invoke(link.text) == true ->
                                        "Open via Tailscale Preview"
                                    link.type == LinkType.URL && detectLocalhostCallback(link.text) != null ->
                                        "Tunnel & Open"
                                    else -> "Open Link"
                                }
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    enabled = openUrl != null,
                                    onClick = {
                                        triggerLink(link)
                                        menuOffset = null
                                    },
                                )
                                if (onLinkAction != null) {
                                    DropdownMenuItem(
                                        text = { Text("Link Actions…") },
                                        onClick = {
                                            onLinkAction(link)
                                            menuOffset = null
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Copy Link") },
                                    onClick = {
                                        clipboard.copyText("link", link.text)
                                        menuOffset = null
                                    },
                                )
                            }
                        }
                    }
                    if (onSearchWord != null) {
                        DropdownMenuItem(
                            text = { Text("Search") },
                            enabled = selText.isNotEmpty(),
                            onClick = {
                                onSearchWord(selText)
                                menuOffset = null
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * xterm button code with the modifier bits apps expect: Shift +4, Alt +8, Ctrl +16.
 * Motion reports add 32 to the result.
 */
internal fun mouseButtonCode(base: Int, modifiers: PointerKeyboardModifiers): Int {
    var code = base
    if (modifiers.isShiftPressed) code += 4
    if (modifiers.isAltPressed) code += 8
    if (modifiers.isCtrlPressed) code += 16
    return code
}

/**
 * Mouse report for [button] at 1-based ([x], [y]). SGR (mode 1006) terminates press with
 * `M` and release with `m`; legacy encoding is `ESC [ M` + (button+32, x+32, y+32), with
 * release adding 3 to the button code.
 */
internal fun mouseReport(
    mode: TerminalMouseModeState,
    button: Int,
    x: Int,
    y: Int,
    pressed: Boolean,
): ByteArray {
    return if (mode.sgrEncoding) {
        val terminator = if (pressed) 'M' else 'm'
        "\u001B[<$button;$x;$y$terminator".toByteArray(Charsets.UTF_8)
    } else {
        val b = (button + if (pressed) 0 else 3) + 32
        byteArrayOf(
            0x1B, '['.code.toByte(), 'M'.code.toByte(),
            b.coerceAtMost(223).toByte(),
            (x + 32).coerceAtMost(223).toByte(),
            (y + 32).coerceAtMost(223).toByte(),
        )
    }
}
