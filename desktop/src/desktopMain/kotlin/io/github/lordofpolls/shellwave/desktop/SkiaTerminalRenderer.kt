package io.github.lordofpolls.shellwave.desktop

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle as EngineTextStyle
import com.termux.terminal.WcWidth
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Typeface
import kotlin.math.roundToInt

/**
 * Skia-backed terminal renderer for the desktop canvas (US1).
 *
 * The shared Compose `TextMeasurer` renderer corrupted some glyphs in this environment
 * ('_' and '|' drawn as diamonds, '@'/'~' displaced) - Skia paragraph shaping repositions
 * glyphs in ways a fixed cell grid cannot tolerate. Drawing each run with
 * `Canvas.drawString` at exact cell coordinates renders correctly (verified headlessly
 * against AWT with the same fonts). The shared DrawScope renderer remains for Android,
 * where the platform text stack does not exhibit the bug.
 *
 * Must only be called on the main dispatcher: [TerminalEmulator] reads are confined.
 */
class SkiaTerminalRenderer(fontSizePx: Float) {

    class Metrics(val fontWidth: Float, val lineHeight: Float, val ascent: Float)

    // Bundled JetBrains Mono (shared-ui composeResources): the system "monospace" match is
    // not trustable - on a minimal fontconfig it resolves to a proportional fallback whose
    // per-glyph advances break the grid ('@' wider than 'X'). The bundled variable font is
    // honestly monospace at every weight (verified by the width dump in tests below).
    private val bundledTypeface: Typeface = loadBundledJetBrainsMono()
    private val regularTypeface: Typeface = bundledTypeface.makeClone(arrayOf(FontVariation("wght", 400f)))
    private val boldTypeface: Typeface = bundledTypeface.makeClone(arrayOf(FontVariation("wght", 700f)))

    private val fontRegular = Font(regularTypeface, fontSizePx).apply { isSubpixel = true }
    private val fontBold = Font(boldTypeface, fontSizePx).apply { isSubpixel = true }
    // No true italic in the variable font: synthetic oblique, like Paint.textSkewX on Android.
    private val fontItalic = Font(regularTypeface, fontSizePx).apply { isSubpixel = true; skewX = -0.25f }
    private val fontBoldItalic = Font(boldTypeface, fontSizePx).apply { isSubpixel = true; skewX = -0.25f }

    private val paint = Paint().apply { isAntiAlias = true }

    val metrics: Metrics = run {
        val fm = fontRegular.metrics
        Metrics(
            fontWidth = fontRegular.measureTextWidth("X").coerceAtLeast(1f),
            lineHeight = (-fm.ascent + fm.descent + fm.leading).coerceAtLeast(1f),
            ascent = -fm.ascent,
        )
    }

    fun gridSize(widthPx: Float, heightPx: Float): Pair<Int, Int> =
        (widthPx / metrics.fontWidth).toInt().coerceAtLeast(1) to
            (heightPx / metrics.lineHeight).toInt().coerceAtLeast(1)

    fun DrawScope.render(emulator: TerminalEmulator, topRow: Int = 0) {
        val canvas = drawContext.canvas.nativeCanvas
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

        // Whole-viewport background so stale glyphs from earlier frames never survive.
        paint.color = palette[EngineTextStyle.COLOR_INDEX_BACKGROUND]
        canvas.drawRect(0f, 0f, size.width, size.height, paint)

        fun drawRun(
            row: Int,
            line: CharArray,
            startColumn: Int,
            runWidthColumns: Int,
            startCharIndex: Int,
            runWidthChars: Int,
            insideCursor: Boolean,
            style: Long,
        ) {
            if (runWidthColumns <= 0 || runWidthChars <= 0) return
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

            val left = startColumn * metrics.fontWidth
            val right = left + runWidthColumns * metrics.fontWidth
            val topY = row * metrics.lineHeight
            val bottomY = topY + metrics.lineHeight

            if (insideCursor) {
                paint.color = palette[EngineTextStyle.COLOR_INDEX_CURSOR]
                var cTop = topY
                var cRight = right
                when (cursorShape) {
                    TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE -> {
                        cTop = bottomY - metrics.lineHeight / 4
                    }
                    TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR -> {
                        cRight -= (right - left) * 3 / 4
                    }
                    else -> Unit
                }
                canvas.drawRect(left, cTop, cRight, bottomY, paint)
                if (cursorShape == TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK) {
                    foreColor = palette[EngineTextStyle.COLOR_INDEX_BACKGROUND]
                }
            } else if (backColor != palette[EngineTextStyle.COLOR_INDEX_BACKGROUND]) {
                paint.color = backColor
                canvas.drawRect(left, topY, right, bottomY, paint)
            }

            if ((effect and EngineTextStyle.CHARACTER_ATTRIBUTE_INVISIBLE) != 0) return

            var textColor = foreColor
            if (dim) {
                val r = (0xFF and (textColor shr 16)) * 2 / 3
                val gCol = (0xFF and (textColor shr 8)) * 2 / 3
                val b = (0xFF and textColor) * 2 / 3
                textColor = -0x1000000 + (r shl 16) + (gCol shl 8) + b
            }

            val font = when {
                bold && italic -> fontBoldItalic
                bold -> fontBold
                italic -> fontItalic
                else -> fontRegular
            }
            paint.color = textColor
            val baseline = topY + metrics.ascent
            val textStr = String(line, startCharIndex, runWidthChars)
            // Fit-to-grid scaling (as in Android's renderer): fallback fonts may advance
            // wide (CJK) glyphs by one cell instead of two, misplacing everything after
            // them. Scale the run horizontally about its left edge when the measured
            // advance disagrees with the column width.
            val measured = font.measureTextWidth(textStr)
            val expected = runWidthColumns * metrics.fontWidth
            val saveCount = if (measured > 0f && kotlin.math.abs(measured - expected) > 0.01f * expected) {
                val count = canvas.save()
                canvas.translate(left, 0f)
                canvas.scale(expected / measured, 1f)
                canvas.translate(-left, 0f)
                count
            } else {
                -1
            }
            canvas.drawString(textStr, left, baseline, font, paint)
            if (saveCount >= 0) canvas.restoreToCount(saveCount)
            if (underline) {
                val fm = font.metrics
                val y = baseline + (fm.underlinePosition ?: (fm.descent * 0.8f))
                paint.color = textColor
                canvas.drawRect(left, y, right, y + (fm.underlineThickness ?: 1f), paint)
            }
            if (strikeThrough) {
                val fm = font.metrics
                val y = baseline + (fm.strikeoutPosition ?: (-metrics.ascent * 0.4f))
                paint.color = textColor
                canvas.drawRect(left, y, right, y + (fm.strikeoutThickness ?: 1f), paint)
            }
        }

        for (row in 0 until rows) {
            val cursorX = if (row == cursorRow && cursorVisible) cursorCol else -1
            val lineObject = screen.allocateFullLineIfNecessary(screen.externalToInternalRow(row + top))
            val lineChars = lineObject.mText
            val charsUsedInLine = lineObject.spaceUsed

            var lastRunStyle = 0L
            var lastRunInsideCursor = false
            var lastRunStartColumn = -1
            var lastRunStartIndex = 0
            var currentCharIndex = 0

            var column = 0
            while (column < columns) {
                val charAtIndex = lineChars[currentCharIndex]
                val charIsHighSurrogate = Character.isHighSurrogate(charAtIndex)
                val charsForCodePoint = if (charIsHighSurrogate) 2 else 1
                val codePoint = if (charIsHighSurrogate) {
                    Character.toCodePoint(charAtIndex, lineChars[currentCharIndex + 1])
                } else {
                    charAtIndex.code
                }
                val codePointWcWidth = WcWidth.width(codePoint)
                val insideCursor = cursorX == column || (codePointWcWidth == 2 && cursorX == column + 1)
                val style = lineObject.getStyle(column)

                if (style != lastRunStyle || insideCursor != lastRunInsideCursor) {
                    if (column != 0) {
                        drawRun(
                            row, lineChars,
                            lastRunStartColumn, column - lastRunStartColumn,
                            lastRunStartIndex, currentCharIndex - lastRunStartIndex,
                            lastRunInsideCursor, lastRunStyle,
                        )
                    }
                    lastRunStyle = style
                    lastRunInsideCursor = insideCursor
                    lastRunStartColumn = column
                    lastRunStartIndex = currentCharIndex
                }
                column += codePointWcWidth
                currentCharIndex += charsForCodePoint
                while (currentCharIndex < charsUsedInLine && WcWidth.width(lineChars, currentCharIndex) <= 0) {
                    currentCharIndex += if (Character.isHighSurrogate(lineChars[currentCharIndex])) 2 else 1
                }
            }

            drawRun(
                row, lineChars,
                lastRunStartColumn, columns - lastRunStartColumn,
                lastRunStartIndex, currentCharIndex - lastRunStartIndex,
                lastRunInsideCursor, lastRunStyle,
            )
        }
    }

    private fun loadBundledJetBrainsMono(): Typeface {
        val path = "/composeResources/io.github.lordofpolls.shellwave.shared.ui.resources/font/jetbrains_mono.ttf"
        val bytes = javaClass.getResourceAsStream(path)?.readBytes()
            ?: error("bundled JetBrains Mono resource missing: $path")
        return FontMgr.default.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes))
            ?: error("could not load bundled JetBrains Mono typeface")
    }

}
