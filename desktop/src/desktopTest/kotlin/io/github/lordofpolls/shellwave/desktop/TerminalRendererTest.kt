package io.github.lordofpolls.shellwave.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TextStyle
import io.github.lordofpolls.shellwave.terminal.DrawScopeTerminalRenderer
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T017: headless renderer checks — feed bytes to a real [TerminalEmulator], render with the
 * production [DrawScopeTerminalRenderer] into a bitmap, and assert on pixels: plain text
 * presence, SGR color, wide-character cell placement, block cursor, and cached glyph rendering.
 */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class TerminalRendererTest {

    private class StubOutput : TerminalOutput() {
        override fun write(data: ByteArray?, offset: Int, count: Int) = Unit
        override fun titleChanged(oldTitle: String?, newTitle: String?) = Unit
        override fun onCopyTextToClipboard(text: String?) = Unit
        override fun onPasteTextFromClipboard() = Unit
        override fun onBell() = Unit
        override fun onColorsChanged() = Unit
    }

    private val client = object : TerminalSessionClient {
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
    }

    private fun emulatorWith(text: String, cols: Int = 40, rows: Int = 6): TerminalEmulator {
        val emu = TerminalEmulator(StubOutput(), cols, rows, 0, 0, 128, client)
        val bytes = text.toByteArray(Charsets.UTF_8)
        emu.append(bytes, bytes.size)
        return emu
    }

    private fun render(emu: TerminalEmulator): Pair<Bitmap, DrawScopeTerminalRenderer.Metrics> {
        val renderer = DrawScopeTerminalRenderer(1f)
        lateinit var capturedMetrics: DrawScopeTerminalRenderer.Metrics
        val scene = ImageComposeScene(width = 480, height = 160, density = Density(1f)) {
            val measurer = rememberTextMeasurer(cacheSize = 256)
            val style = remember {
                ComposeTextStyle(
                    fontSize = TextUnit(20f, TextUnitType.Sp),
                    fontFamily = FontFamily.Monospace,
                )
            }
            capturedMetrics = renderer.metrics(measurer, style)
            Canvas(Modifier.fillMaxSize()) {
                with(renderer) { render(emu, measurer, style, topRow = 0) }
            }
        }
        try {
            val image = scene.render(0L)
            val bitmap = Bitmap().apply { allocPixels(image.imageInfo) }
            image.readPixels(bitmap)
            return bitmap to capturedMetrics
        } finally {
            scene.close()
        }
    }

    private fun countInBand(
        bitmap: Bitmap, x0: Int, x1: Int, y0: Int, y1: Int, matches: (Int) -> Boolean,
    ): Int {
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            if (matches(bitmap.getColor(x, y))) n++
        }
        return n
    }

    @Test
    fun plainTextRendersGlyphsAboveBackground() {
        val emu = emulatorWith("HELLO")
        val (bitmap, metrics) = render(emu)
        val bg = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]
        val lineH = metrics.lineHeight.toInt()
        val glyphs = countInBand(bitmap, 0, 200, 0, lineH) { it != bg }
        assertTrue("expected glyph pixels on line 0, got $glyphs", glyphs > 50)
    }

    @Test
    fun sgrRedProducesRedPixels() {
        val emu = emulatorWith("\u001B[31mREDTEXT\u001B[0m")
        val (bitmap, metrics) = render(emu)
        val lineH = metrics.lineHeight.toInt()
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
        val (bitmap, metrics) = render(emu)
        val bg = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]
        val fw = metrics.fontWidth.toInt().coerceAtLeast(1)
        val lineH = metrics.lineHeight.toInt()
        val inCol4 = countInBand(bitmap, 4 * fw, 5 * fw, 0, lineH) { it != bg }
        val inCol2 = countInBand(bitmap, 2 * fw, 3 * fw, 0, lineH) { it != bg }
        assertTrue("expected wide glyph pixels in column 2 band, got $inCol2", inCol2 > 10)
        assertTrue("expected Z glyph pixels in column 4 band, got $inCol4", inCol4 > 5)
    }

    @Test
    fun blockCursorPaintsCursorCell() {
        val emu = emulatorWith("AB")
        val (bitmap, metrics) = render(emu)
        val cursorColor = emu.mColors.mCurrentColors[TextStyle.COLOR_INDEX_CURSOR]
        val fw = metrics.fontWidth.toInt().coerceAtLeast(1)
        val lineH = metrics.lineHeight.toInt()
        // Cursor sits after "AB" (column 2). Most of that cell should be cursor-colored.
        val hits = countInBand(bitmap, 2 * fw, 3 * fw, 0, lineH) { it == cursorColor }
        assertTrue("expected cursor-colored pixels in column 2, got $hits", hits > (fw * lineH) / 3)
    }

    @Test
    fun drawScopeTerminalRendererCachesGlyphsAndOverridesTextColor() {
        val emu = emulatorWith("A B\u001B[1;31mRED\u001B[0m \u001B[4mU\u001B[0m")
        val renderer = DrawScopeTerminalRenderer(1f)
        val scene = ImageComposeScene(width = 480, height = 120, density = Density(1f)) {
            val measurer = rememberTextMeasurer(cacheSize = 256)
            val style = remember {
                ComposeTextStyle(
                    fontSize = TextUnit(20f, TextUnitType.Sp),
                    fontFamily = FontFamily.Monospace,
                    color = Color.Green, // ensure drawText color overrides baseStyle color
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                with(renderer) { render(emu, measurer, style, topRow = 0) }
            }
        }
        try {
            val image1 = scene.render(0L)
            // Render a second frame to exercise the cached TextLayoutResult path.
            val image2 = scene.render(16_000_000L)
            val bitmap = Bitmap().apply { allocPixels(image2.imageInfo) }
            image2.readPixels(bitmap)
            var redPixels = 0
            var greenPixels = 0
            var lightPixels = 0
            for (y in 0 until 32) {
                for (x in 0 until 240) {
                    val c = bitmap.getColor(x, y)
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    if (r > 150 && g < 110 && b < 110) redPixels++
                    if (g > 150 && r < 110 && b < 110) greenPixels++
                    if (r > 150 && g > 150 && b > 150) lightPixels++
                }
            }
            assertTrue("expected non-null first frame", image1.width == 480)
            assertTrue("expected SGR red pixels from cached DrawScopeTerminalRenderer, got $redPixels", redPixels > 15)
            assertTrue("expected default foreground pixels (not baseStyle green), got light=$lightPixels green=$greenPixels", lightPixels > 10 && greenPixels == 0)
        } finally {
            scene.close()
        }
    }
}
