/*
 * Shared terminal canvas (T022): hosts the Compose Canvas that draws a Termux
 * [TerminalEmulator] with the shared `DrawScope` renderer
 * ([DrawScopeTerminalRenderer] in this package) — the same implementation renders on
 * Android and Linux Desktop. Selection highlight and OSC 8 link underlines are drawn
 * here as cell-rectangle overlays on top of the glyphs.
 */
package io.github.lordofpolls.shellwave.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle
import kotlin.math.max
import kotlin.math.min

val DEFAULT_TERMINAL_TEXT_SIZE_SP = 14.sp

/**
 * Redraws without recomposing: [frame] is read during the draw phase, so bumping it elsewhere
 * scopes Compose's invalidation to this draw. The session screen coalesces those to ~16 ms.
 *
 * [topRow] is the external buffer row at the viewport's top (`<= 0`; 0 is the live screen bottom).
 * [onMeasured] fires with the new (cols, rows, cellWidthPx, cellHeightPx) whenever the pixel size
 * or font metrics change, undebounced.
 */
@Composable
fun TerminalCanvas(
    emulator: TerminalEmulator?,
    frame: IntState,
    onMeasured: (cols: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) -> Unit,
    modifier: Modifier = Modifier,
    fontSizeSp: TextUnit = DEFAULT_TERMINAL_TEXT_SIZE_SP,
    fontFamily: FontFamily = FontFamily.Monospace,
    lineHeightMultiplier: Float = 1f,
    topRow: Int = 0,
    selection: TerminalSelection? = null,
    selectionColor: Int = 0x662196F3,
    visibleLinks: List<TerminalLink> = emptyList(),
) {
    val measurer = rememberTextMeasurer()
    val textStyle = remember(fontSizeSp, fontFamily) {
        ComposeTextStyle(fontSize = fontSizeSp, fontFamily = fontFamily)
    }
    val renderer =
        remember(fontSizeSp, fontFamily, lineHeightMultiplier) {
            DrawScopeTerminalRenderer(lineHeightMultiplier)
        }

    // A font resize changes the cell grid without the layout box resizing, so cols/rows have to be
    // recomputed on a renderer change too, beyond onSizeChanged.
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(renderer, textStyle, boxSize) {
        if (boxSize.width == 0 || boxSize.height == 0) return@LaunchedEffect
        val metrics = renderer.metrics(measurer, textStyle)
        val cellWidthPx = metrics.fontWidth.toInt().coerceAtLeast(1)
        val cellHeightPx = metrics.lineHeight.toInt().coerceAtLeast(1)
        val cols = max(1, boxSize.width / cellWidthPx)
        val rows = max(1, boxSize.height / cellHeightPx)
        onMeasured(cols, rows, cellWidthPx, cellHeightPx)
    }

    Canvas(
        modifier =
            modifier
                .fillMaxSize()
                // drawTerminal calls the raw Canvas's drawColor(), which paints the current clip
                // rect and not this composable's measured bounds; unclipped, the fill bleeds into
                // whatever is above it.
                .clipToBounds()
                .onSizeChanged { size -> boxSize = size },
    ) {
        drawTerminal(emulator, renderer, measurer, textStyle, frame, topRow, selection, selectionColor, visibleLinks)
    }
}

private fun DrawScope.drawTerminal(
    emulator: TerminalEmulator?,
    renderer: DrawScopeTerminalRenderer,
    measurer: androidx.compose.ui.text.TextMeasurer,
    textStyle: ComposeTextStyle,
    frame: IntState,
    topRow: Int,
    selection: TerminalSelection?,
    selectionColor: Int,
    visibleLinks: List<TerminalLink>,
) {
    @Suppress("UNUSED_EXPRESSION")
    frame.intValue

    if (emulator != null) {
        val metrics = renderer.metrics(measurer, textStyle)
        // The shared renderer paints the full viewport background itself (palette
        // background, inverted under reverse video), so no separate clear is needed.
        with(renderer) { render(emulator, measurer, textStyle, topRow) }
        if (visibleLinks.isNotEmpty()) {
            drawLinkUnderlines(emulator, metrics.fontWidth, metrics.lineHeight, topRow, visibleLinks)
        }
        if (selection != null) drawSelectionHighlight(
            emulator,
            metrics.fontWidth,
            metrics.lineHeight,
            topRow,
            selection.normalized(),
            selectionColor
        )
    }
}

private fun DrawScope.drawLinkUnderlines(
    emulator: TerminalEmulator,
    cellWidth: Float,
    cellHeight: Float,
    topRow: Int,
    links: List<TerminalLink>,
) {
    val fg = emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND]
    val underlineColor = Color(fg).copy(alpha = 0.45f)
    val strokeWidth = max(1f, cellHeight * 0.06f)

    for (link in links) {
        if (link.type != LinkType.URL) continue
        for (span in link.spans) {
            val screenRow = span.row - topRow
            if (screenRow < 0 || screenRow >= emulator.mRows) continue
            val y = (screenRow + 1) * cellHeight - strokeWidth
            val startX = span.startCol * cellWidth
            val endX = (span.endCol + 1) * cellWidth
            if (endX > startX) {
                drawLine(
                    color = underlineColor,
                    start = Offset(startX, y),
                    end = Offset(endX, y),
                    strokeWidth = strokeWidth,
                )
            }
        }
    }
}

/**
 * Drawn over whatever the glyph renderer already painted, rather than threading a selection
 * rectangle through the row loop. [highlightColor] comes from the caller because
 * the engine's colour model has no selection slot at all.
 */
private fun DrawScope.drawSelectionHighlight(
    emulator: TerminalEmulator,
    cellWidth: Float,
    cellHeight: Float,
    topRow: Int,
    selection: TerminalSelection,
    highlightColor: Int
) {
    val highlight = Color(highlightColor)
    val firstScreenRow = max(0, selection.startRow - topRow)
    val lastScreenRow = min(emulator.mRows - 1, selection.endRow - topRow)
    if (firstScreenRow > lastScreenRow) return
    for (screenRow in firstScreenRow..lastScreenRow) {
        val externalRow = screenRow + topRow
        val startCol = if (externalRow == selection.startRow) selection.startCol else 0
        val endColExclusive =
            if (externalRow == selection.endRow) selection.endCol + 1 else emulator.mColumns
        drawRect(
            color = highlight,
            topLeft = Offset(startCol * cellWidth, screenRow * cellHeight),
            size = Size((endColExclusive - startCol) * cellWidth, cellHeight),
        )
    }
}
