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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import com.termux.terminal.TerminalEmulator
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import kotlinx.coroutines.launch

/**
 * Desktop pointer layer for terminal sessions (specs/001-linux-desktop-client, T023):
 * drag selection (with PRIMARY publication on release), double-click word / triple-click
 * line selection, middle-click PRIMARY paste, Ctrl+click link opening (OSC 8 links from
 * [osc8Links] plus detected URLs), right-click context menu (Copy / Paste / Open Link /
 * Search), and scroll routing — wheel events go to the remote as SGR/legacy mouse reports
 * while the app tracks mouse mode, otherwise they scroll the local viewport via
 * [onScrollRows].
 *
 * All emulator reads happen here on the UI (Main) thread, preserving thread confinement.
 * The overlay records its own anchor/cell state; rendering the selection highlight is the
 * only drawing it does.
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
    modifier: Modifier = Modifier,
) {
    var selection by remember { mutableStateOf<TerminalSelection?>(null) }
    var menuOffset by remember { mutableStateOf<Offset?>(null) }
    var menuLink by remember { mutableStateOf<TerminalLink?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun cellAt(emulator: TerminalEmulator, pos: Offset): Pair<Int, Int> {
        val col = if (fontWidthPx > 0f) (pos.x / fontWidthPx).toInt() else 0
        val rowOnScreen = if (lineHeightPx > 0f) (pos.y / lineHeightPx).toInt() else 0
        return col.coerceIn(0, (emulator.mColumns - 1).coerceAtLeast(0)) to
            (topRowProvider() + rowOnScreen)
    }

    fun selectedText(emulator: TerminalEmulator, sel: TerminalSelection): String {
        val n = sel.normalized()
        return emulator.getSelectedText(n.startCol, n.startRow, n.endCol, n.endRow)
    }

    Box(
        modifier.fillMaxSize().pointerInput(emulatorProvider, fontWidthPx, lineHeightPx) {
            var anchor: Pair<Int, Int>? = null
            var selecting = false
            var selectionMoved = false
            var lastPressTimeMs = 0L
            var lastPressCell: Pair<Int, Int>? = null
            var clickCount = 0

            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull() ?: continue
                    val emulator = emulatorProvider() ?: continue
                    val pos = change.position

                    when (event.type) {
                        PointerEventType.Scroll -> {
                            val deltaY = change.scrollDelta.y
                            if (deltaY != 0f) {
                                change.consume()
                                val (col, row) = cellAt(emulator, pos)
                                val screenRow = (row - topRowProvider() + 1).coerceAtLeast(1)
                                val mode = mouseMode()
                                if (mode.isMouseTrackingActive && !mode.altScrollMode) {
                                    val button = if (deltaY < 0) 64 else 65
                                    onMouseBytes(mouseReport(mode, button, col + 1, screenRow, pressed = true))
                                } else {
                                    onScrollRows(if (deltaY < 0) -3 else 3)
                                }
                            }
                        }

                        PointerEventType.Press -> {
                            onActivate()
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
                                    menuLink = linkAt(emulator, row, col, osc8Links())
                                    menuOffset = pos
                                }

                                event.button == PointerButton.Tertiary -> {
                                    change.consume()
                                    clipboard.pastePrimarySelection()?.let(onPasteText)
                                }

                                event.buttons.isPrimaryPressed -> {
                                    val ctrlClick = event.keyboardModifiers.isCtrlPressed ||
                                        event.keyboardModifiers.isMetaPressed
                                    if (ctrlClick) {
                                        change.consume()
                                        val link = linkAt(emulator, row, col, osc8Links())
                                        val url = link?.displayLabel ?: link?.text
                                        if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                                            scope.launch { linkOpener.openExternalUrl(url) }
                                        }
                                        continue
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
                                            TerminalSelection(col, row, col, row)
                                        }
                                    }
                                }
                            }
                        }

                        PointerEventType.Move -> {
                            if (selecting && event.buttons.isPrimaryPressed) {
                                val a = anchor ?: continue
                                val (col, row) = cellAt(emulator, pos)
                                val snappedCol = validColumn(emulator, row, col)
                                if (snappedCol != a.first || row != a.second) selectionMoved = true
                                selection = TerminalSelection(a.first, a.second, snappedCol, row)
                            }
                        }

                        PointerEventType.Release -> {
                            if (selecting) {
                                selecting = false
                                // X11 convention: a *drag* selection becomes PRIMARY immediately.
                                // A bare click (anchor == end, never moved) publishes nothing.
                                if (selectionMoved) {
                                    selection?.let { sel ->
                                        val text = selectedText(emulator, sel)
                                        if (text.isNotBlank()) clipboard.copyPrimarySelection(text.trimEnd())
                                    }
                                }
                                selectionMoved = false
                            }
                        }
                    }
                }
            }
        },
    ) {
        // Selection highlight (read in draw phase via the snapshot state above).
        Canvas(Modifier.fillMaxSize()) {
            val sel = selection?.normalized() ?: return@Canvas
            val emu = emulatorProvider() ?: return@Canvas
            val top = topRowProvider()
            val highlight = Color(0x552196F3)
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
                        val url = link.displayLabel ?: link.text
                        DropdownMenuItem(
                            text = { Text("Open Link") },
                            enabled = url.startsWith("http://") || url.startsWith("https://"),
                            onClick = {
                                scope.launch { linkOpener.openExternalUrl(url) }
                                menuOffset = null
                            },
                        )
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
