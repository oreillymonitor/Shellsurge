package io.github.lordofpolls.shellwave.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** T023: xterm mouse report encoding (SGR 1006 and legacy) for wheel/press/release. */
class DesktopTerminalPointerOverlayTest {

    private val sgr = TerminalMouseModeState(activeTrackingMode = 1002, sgrEncoding = true)
    private val legacy = TerminalMouseModeState(activeTrackingMode = 1000, sgrEncoding = false)

    @Test
    fun sgrWheelUpPress() {
        assertArrayEquals(
            "\u001B[<64;5;3M".toByteArray(Charsets.UTF_8),
            mouseReport(sgr, button = 64, x = 5, y = 3, pressed = true),
        )
    }

    @Test
    fun sgrReleaseUsesLowercaseM() {
        assertArrayEquals(
            "\u001B[<0;5;3m".toByteArray(Charsets.UTF_8),
            mouseReport(sgr, button = 0, x = 5, y = 3, pressed = false),
        )
    }

    @Test
    fun legacyPressPacksBytes() {
        // ESC [ M, then button+32, x+32, y+32.
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 32, 37, 35),
            mouseReport(legacy, button = 0, x = 5, y = 3, pressed = true),
        )
    }

    @Test
    fun legacyReleaseAddsThreeToButton() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 35, 37, 35),
            mouseReport(legacy, button = 0, x = 5, y = 3, pressed = false),
        )
    }
}
