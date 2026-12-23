package io.github.lordofpolls.shellwave.terminal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle as EngineTextStyle
import com.termux.terminal.WcWidth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compose `DrawScope` port of the Android `TerminalRenderer` (T022): same run-splitting,
 * palette, reverse-video and cursor logic, drawn with [TextMeasurer] instead of
 * `android.graphics.Paint` so Android and Linux Desktop share one implementation.
 *
 * Cell width always comes from a single reference-glyph measurement ([Metrics.fontWidth])
 * applied uniformly, never from per-glyph advances - the grid must not depend on the font's
 * honesty about being monospace. Runs whose measured width disagrees with their column
 * width are scaled horizontally to fit, exactly as the Android renderer does.
 *
 * Must only be called on the main dispatcher: [TerminalEmulator] reads are thread-confined.
 */
class DrawScopeTerminalRenderer(
    /** Scales the measured line height (Android TerminalRenderer parity). */
    private val lineHeightMultiplier: Float = 1f,
) {

    data class Metrics(
        /** Width of one cell in pixels, from the reference glyph. */
        val fontWidth: Float,
        /** Full line height in pixels. */
        val lineHeight: Float,
        /** Baseline offset from the top of a line, in pixels. */
        val ascent: Float,
    )

    private var metricsStyle: TextStyle? = null
    private var cachedMetrics: Metrics? = null
    private var asciiMeasures: FloatArray? = null
    private val glyphLayouts = HashMap<Long, TextLayoutResult>(256)

    fun metrics(measurer: TextMeasurer, baseStyle: TextStyle): Metrics {
        cachedMetrics?.takeIf { metricsStyle == baseStyle }?.let { return it }
        glyphLayouts.clear()
        val layout = measurer.measure(AnnotatedString("X"), baseStyle)
        val metrics = Metrics(
            fontWidth = layout.size.width.toFloat().coerceAtLeast(1f),
            lineHeight = (layout.size.height * lineHeightMultiplier).coerceAtLeast(1f),
            ascent = layout.getLineBaseline(0),
        )
        metricsStyle = baseStyle
        cachedMetrics = metrics
        asciiMeasures = FloatArray(127) { code ->
            if (code == 0) 0f else measurer.measure(AnnotatedString(code.toChar().toString()), baseStyle).size.width.toFloat()
        }
        return metrics
    }

    /** [topRow] is the external buffer row (`<= 0`; 0 is the live screen) at the viewport's top. */
    fun DrawScope.render(
        emulator: TerminalEmulator,
        measurer: TextMeasurer,
        baseStyle: TextStyle,
        topRow: Int = 0,
    ) {
        val m = metrics(measurer, baseStyle)
        val measures = asciiMeasures!!
        val reverseVideo = emulator.isReverseVideo
        val rows = emulator.mRows
        val columns = emulator.mColumns
        val cursorCol = emulator.cursorCol
        val cursorRow = emulator.cursorRow
        val screen = emulator.screen
        val top = topRow.coerceAtLeast(-screen.activeTranscriptRows)
        val cursorVisible = emulator.shouldCursorBeVisible() && top == 0
        val palette = emulator.mColors.mCurrentColors
        val cursorShape = emulator.cursorStyle

        // Background for the whole viewport: palette background, inverted under reverse video.
        val bgColor = palette[EngineTextStyle.COLOR_INDEX_BACKGROUND]
        drawRect(
            color = drawColor(argb = if (reverseVideo) palette[EngineTextStyle.COLOR_INDEX_FOREGROUND] else bgColor),
            size = size,
        )

        fun measureCodePoint(codePoint: Int, line: CharArray, index: Int, chars: Int): Float =
            if (codePoint < measures.size) {
                measures[codePoint]
            } else {
                measurer.measure(AnnotatedString(String(line, index, chars)), baseStyle).size.width.toFloat()
            }

        fun drawRun(
            row: Int,
            line: CharArray,
            startColumn: Int,
            runWidthColumns: Int,
            startCharIndex: Int,
            runWidthChars: Int,
            measuredWidth: Float,
            insideCursor: Boolean,
            style: Long,
        ) {
            if (runWidthColumns <= 0) return
            var foreColor = EngineTextStyle.decodeForeColor(style)
            val effect = EngineTextStyle.decodeEffect(style)
            var backColor = EngineTextStyle.decodeBackColor(style)
            val bold = (effect and (EngineTextStyle.CHARACTER_ATTRIBUTE_BOLD or EngineTextStyle.CHARACTER_ATTRIBUTE_BLINK)) != 0
            val underline = (effect and EngineTextStyle.CHARACTER_ATTRIBUTE_UNDERLINE) != 0
            val italic = (effect and EngineTextStyle.CHARACTER_ATTRIBUTE_ITALIC) != 0
            val strikeThrough = (effect and EngineTextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH) != 0
            val dim = (effect and EngineTextStyle.CHARACTER_ATTRIBUTE_DIM) != 0

            if ((foreColor and -0x1000000) != -0x1000000) {
                if (bold && foreColor in 0..7) foreColor += 8
                foreColor = palette[foreColor]
            }
            if ((backColor and -0x1000000) != -0x1000000) {
                backColor = palette[backColor]
            }
            val reverseVideoHere = reverseVideo xor ((effect and EngineTextStyle.CHARACTER_ATTRIBUTE_INVERSE) != 0)
            if (reverseVideoHere) {
                val tmp = foreColor; foreColor = backColor; backColor = tmp
            }
            if (insideCursor) {
                val cursorColor = palette[EngineTextStyle.COLOR_INDEX_CURSOR]
                var cursorTop = row * m.lineHeight
                var cursorBottom = cursorTop + m.lineHeight
                var left = startColumn * m.fontWidth
                var right = left + runWidthColumns * m.fontWidth
                when (cursorShape) {
                    TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE -> {
                        val h = (cursorBottom - cursorTop) / 4
                        cursorTop = cursorBottom - h
                    }
                    TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR -> {
                        right -= (right - left) * 3 / 4
                    }
                    else -> Unit
                }
                drawRect(
                    color = drawColor(cursorColor),
                    topLeft = Offset(left, cursorTop),
                    size = Size(right - left, cursorBottom - cursorTop),
                )
                if (cursorShape == TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK) {
                    foreColor = drawColor(cursorColor).let { palette[EngineTextStyle.COLOR_INDEX_BACKGROUND] }
                    backColor = cursorColor
                }
            } else if (backColor != palette[EngineTextStyle.COLOR_INDEX_BACKGROUND] && !reverseVideoHere) {
                drawRect(
                    color = drawColor(backColor),
                    topLeft = Offset(startColumn * m.fontWidth, row * m.lineHeight),
                    size = Size(runWidthColumns * m.fontWidth, m.lineHeight),
                )
            } else if (reverseVideoHere) {
                drawRect(
                    color = drawColor(backColor),
                    topLeft = Offset(startColumn * m.fontWidth, row * m.lineHeight),
                    size = Size(runWidthColumns * m.fontWidth, m.lineHeight),
                )
            }

            if ((effect and EngineTextStyle.CHARACTER_ATTRIBUTE_INVISIBLE) != 0) return

            var textColor = foreColor
            if (dim) {
                val r = (0xFF and (textColor shr 16)) * 2 / 3
                val g = (0xFF and (textColor shr 8)) * 2 / 3
                val b = (0xFF and textColor) * 2 / 3
                textColor = -0x1000000 + (r shl 16) + (g shl 8) + b
            }

            var decoration = TextDecoration.None
            if (underline) decoration = decoration + TextDecoration.Underline
            if (strikeThrough) decoration = decoration + TextDecoration.LineThrough

            val styleBits = (if (bold) 1 else 0) or
                (if (italic) 2 else 0) or
                (if (underline) 4 else 0) or
                (if (strikeThrough) 8 else 0)
            val glyphStyle = baseStyle.copy(
                color = Color.Unspecified,
                fontWeight = if (bold) FontWeight.Bold else baseStyle.fontWeight,
                fontStyle = if (italic) FontStyle.Italic else baseStyle.fontStyle,
                textDecoration = decoration,
            )
            val drawTextColor = drawColor(textColor)
            if (runWidthChars <= 0) return
            // Per-codepoint layouts, cached by (codePoint, styleBits): shaping a whole run through one
            // paragraph lets Skia reposition glyphs (justification/fallback), which puts
            // individual glyphs in the wrong cell. Terminals need cells, not paragraphs.
            var col = startColumn
            var idx = startCharIndex
            val endIdx = startCharIndex + runWidthChars
            while (idx < endIdx) {
                val ch = line[idx]
                val charIsHighSurrogate = Character.isHighSurrogate(ch)
                val cp = if (charIsHighSurrogate && idx + 1 < endIdx) {
                    Character.toCodePoint(ch, line[idx + 1])
                } else {
                    ch.code
                }
                val charWidth = WcWidth.width(cp).coerceAtLeast(1)
                if (cp >= 0x20 && !(cp == 0x20 && !underline && !strikeThrough)) {
                    val key = (cp.toLong() shl 4) or styleBits.toLong()
                    var layout = glyphLayouts[key]
                    if (layout == null) {
                        if (glyphLayouts.size >= 2048) glyphLayouts.clear()
                        layout = measurer.measure(AnnotatedString(String(Character.toChars(cp))), glyphStyle)
                        glyphLayouts[key] = layout
                    }
                    drawText(
                        textLayoutResult = layout,
                        color = drawTextColor,
                        topLeft = Offset(col * m.fontWidth, row * m.lineHeight),
                    )
                }
                col += charWidth
                idx += if (charIsHighSurrogate) 2 else 1
                while (idx < endIdx && WcWidth.width(line, idx) <= 0) {
                    idx += if (Character.isHighSurrogate(line[idx])) 2 else 1
                }
            }
        }

        for (row in 0 until rows) {
            val cursorX = if (row == cursorRow && cursorVisible) cursorCol else -1
            val lineObject = screen.allocateFullLineIfNecessary(screen.externalToInternalRow(row + top))
            val line = lineObject.mText
            val charsUsedInLine = lineObject.spaceUsed

            var lastRunStyle = 0L
            var lastRunInsideCursor = false
            var lastRunStartColumn = -1
            var lastRunStartIndex = 0
            var lastRunFontWidthMismatch = false
            var currentCharIndex = 0
            var measuredWidthForRun = 0f

            var column = 0
            while (column < columns) {
                val charAtIndex = line[currentCharIndex]
                val charIsHighSurrogate = Character.isHighSurrogate(charAtIndex)
                val charsForCodePoint = if (charIsHighSurrogate) 2 else 1
                val codePoint = if (charIsHighSurrogate) {
                    Character.toCodePoint(charAtIndex, line[currentCharIndex + 1])
                } else {
                    charAtIndex.code
                }
                val codePointWcWidth = WcWidth.width(codePoint)
                val insideCursor = cursorX == column || (codePointWcWidth == 2 && cursorX == column + 1)
                val style = lineObject.getStyle(column)

                val measuredCodePointWidth = measureCodePoint(codePoint, line, currentCharIndex, charsForCodePoint)
                val fontWidthMismatch = m.fontWidth > 0f &&
                    abs(measuredCodePointWidth / m.fontWidth - codePointWcWidth) > 0.01

                if (style != lastRunStyle || insideCursor != lastRunInsideCursor || fontWidthMismatch || lastRunFontWidthMismatch) {
                    if (column != 0) {
                        drawRun(
                            row, line,
                            lastRunStartColumn, column - lastRunStartColumn,
                            lastRunStartIndex, currentCharIndex - lastRunStartIndex,
                            measuredWidthForRun, lastRunInsideCursor, lastRunStyle,
                        )
                    }
                    measuredWidthForRun = 0f
                    lastRunStyle = style
                    lastRunInsideCursor = insideCursor
                    lastRunStartColumn = column
                    lastRunStartIndex = currentCharIndex
                    lastRunFontWidthMismatch = fontWidthMismatch
                }
                measuredWidthForRun += measuredCodePointWidth
                column += codePointWcWidth
                currentCharIndex += charsForCodePoint
                while (currentCharIndex < charsUsedInLine && WcWidth.width(line, currentCharIndex) <= 0) {
                    currentCharIndex += if (Character.isHighSurrogate(line[currentCharIndex])) 2 else 1
                }
            }

            drawRun(
                row, line,
                lastRunStartColumn, columns - lastRunStartColumn,
                lastRunStartIndex, currentCharIndex - lastRunStartIndex,
                measuredWidthForRun, lastRunInsideCursor, lastRunStyle,
            )
        }
    }

    private fun drawColor(argb: Int): Color = Color(argb.toLong() and 0xFFFFFFFFL)

    /** Suggested grid size for a pixel viewport, for PTY resize handling. */
    fun gridSize(measurements: Metrics, widthPx: Float, heightPx: Float): Pair<Int, Int> {
        val cols = (widthPx / measurements.fontWidth).toInt().coerceAtLeast(1)
        val rows = (heightPx / measurements.lineHeight).toInt().coerceAtLeast(1)
        return cols to rows
    }

    companion object {
        /** Pixel cell size the Android renderer would report for resize callbacks. */
        fun cellPx(m: Metrics): Pair<Int, Int> =
            m.fontWidth.roundToInt().coerceAtLeast(1) to m.lineHeight.roundToInt().coerceAtLeast(1)
    }
}
