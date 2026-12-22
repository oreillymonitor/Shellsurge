package io.github.lordofpolls.shellwave.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TextStyle
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T017: headless renderer checks — feed bytes to a real [TerminalEmulator], render with
 * [SkiaTerminalRenderer] into a bitmap, and assert on pixels: plain text presence, SGR
 * color, wide-character cell placement, and the block cursor.
 */
class TerminalRendererTest {

    private class StubOutput : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) = Unit
        override fun titleChanged(oldTitle: String, newTitle: String) = Unit
        override fun onCopyTextToClipboard(text: String) = Unit
        override fun onPasteTextFromClipboard() = Unit
        override fun onBell() = Unit
        override fun onColorsChanged() = Unit
    }

    private val client = object : TerminalSessionClient {
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String, message: String) = Unit
        override fun logWarn(tag: String, message: String) = Unit
        override fun logInfo(tag: String, message: String) = Unit
        override fun logDebug(tag: String, message: String) = Unit
        override fun logVerbose(tag: String, message: String) = Unit
    }

    private fun emulatorWith(text: String, cols: Int = 40, rows: Int = 6): TerminalEmulator {
        val emu = TerminalEmulator(StubOutput(), cols, rows, 0, 0, 128, client)
        val bytes = text.toByteArray(Charsets.UTF_8)
        emu.append(bytes, bytes.size)
        return emu
    }

    private fun render(emu: TerminalEmulator): Pair<ImageBitmap, SkiaTerminalRenderer> {
        val renderer = SkiaTerminalRenderer(fontSizePx = 20f)
        val bitmap = ImageBitmap(480, 160)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = androidx.compose.ui.graphics.Canvas(bitmap),
            size = Size(480f, 160f),
        ) {
            with(renderer) { render(emu) }
        }
        return bitmap to renderer
    }

    private fun argb(bitmap: ImageBitmap, x: Int, y: Int): Int {
        val c = bitmap.toPixelMap()[x, y]
        return (c.alpha * 255).toInt() shl 24 or
            ((c.red * 255).toInt() shl 16) or
            ((c.green * 255).toInt() shl 8) or
            (c.blue * 255).toInt()
    }

    private fun countInBand(
        bitmap: ImageBitmap, x0: Int, x1: Int, y0: Int, y1: Int, matches: (Int) -> Boolean,
    ): Int {
        val map = bitmap.toPixelMap()
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = map[x, y]
            val argb = (c.alpha * 255).toInt() shl 24 or
                ((c.red * 255).toInt() shl 16) or ((c.green * 255).toInt() shl 8) or (c.blue * 255).toInt()
            if (matches(argb)) n++
        }
        return n
    }

    @Test
    fun plainTextRendersGlyphsAboveBackground() {
        val emu = emulatorWith("HELLO")
        val (bitmap, renderer) = render(emu)
        val bg = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]
        val lineH = renderer.metrics.lineHeight.toInt()
        val glyphs = countInBand(bitmap, 0, 200, 0, lineH) { it != bg }
        assertTrue("expected glyph pixels on line 0, got $glyphs", glyphs > 50)
    }

    @Test
    fun sgrRedProducesRedPixels() {
        val emu = emulatorWith("\u001B[31mREDTEXT\u001B[0m")
        val (bitmap, renderer) = render(emu)
        val lineH = renderer.metrics.lineHeight.toInt()
        val reds = countInBand(bitmap, 0, 300, 0, lineH) { argb ->
            val r = argb shr 16 and 0xFF
            val g = argb shr 8 and 0xFF
            val b = argb and 0xFF
            r > 150 && g < 110 && b < 110
        }
        assertTrue("expected red SGR pixels, got $reds", reds > 20)
    }

    @Test
    fun wideCharsAdvanceTwoCells() {
        // Two wide CJK chars occupy columns 0-3; Z must land in column 4's band.
        val emu = emulatorWith("你好Z")
        val (bitmap, renderer) = render(emu)
        val bg = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]
        val fw = renderer.metrics.fontWidth.toInt().coerceAtLeast(1)
        val lineH = renderer.metrics.lineHeight.toInt()
        val inCol4 = countInBand(bitmap, 4 * fw, 5 * fw, 0, lineH) { it != bg }
        val inCol2 = countInBand(bitmap, 2 * fw, 3 * fw, 0, lineH) { it != bg }
        assertTrue("expected wide glyph pixels in column 2 band, got $inCol2", inCol2 > 10)
        assertTrue("expected Z glyph pixels in column 4 band, got $inCol4", inCol4 > 5)
    }

    @Test
    fun blockCursorPaintsCursorCell() {
        val emu = emulatorWith("AB")
        val (bitmap, renderer) = render(emu)
        val cursorColor = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_CURSOR]
        val fw = renderer.metrics.fontWidth.toInt().coerceAtLeast(1)
        val lineH = renderer.metrics.lineHeight.toInt()
        // Cursor sits after "AB" (column 2). Most of that cell should be cursor-colored.
        val hits = countInBand(bitmap, 2 * fw, 3 * fw, 0, lineH) { it == cursorColor }
        assertTrue("expected cursor-colored pixels in column 2, got $hits", hits > (fw * lineH) / 3)
    }
}
