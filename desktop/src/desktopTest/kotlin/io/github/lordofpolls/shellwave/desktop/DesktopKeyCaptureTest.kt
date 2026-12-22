package io.github.lordofpolls.shellwave.desktop

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** T018: PTY chords must pass through unmodified; only `Ctrl+Shift+*` belongs to the app. */
class DesktopKeyCaptureTest {

    private fun bytes(
        key: Key,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        ch: Int = 0xFFFD,
        cursorApp: Boolean = false,
        keypadApp: Boolean = false,
    ): ByteArray? = DesktopKeyCapture.ptyBytes(key, ctrl, alt, shift, ch, cursorApp, keypadApp)

    @Test
    fun ctrlLettersAreControlBytes() {
        assertArrayEquals(byteArrayOf(3), bytes(Key.C, ctrl = true, ch = 'c'.code))
        assertArrayEquals(byteArrayOf(4), bytes(Key.D, ctrl = true, ch = 'd'.code))
        assertArrayEquals(byteArrayOf(26), bytes(Key.Z, ctrl = true, ch = 'z'.code))
        assertArrayEquals(byteArrayOf(12), bytes(Key.L, ctrl = true, ch = 'l'.code))
        assertArrayEquals(byteArrayOf(18), bytes(Key.R, ctrl = true, ch = 'r'.code))
    }

    @Test
    fun plainPrintablePassesNativeChar() {
        assertArrayEquals("a".toByteArray(), bytes(Key.A, ch = 'a'.code))
        assertArrayEquals("A".toByteArray(), bytes(Key.A, shift = true, ch = 'A'.code))
        assertArrayEquals("é".toByteArray(Charsets.UTF_8), bytes(Key.E, ch = 0xE9))
    }

    @Test
    fun altPrintableIsEscPrefixed() {
        assertArrayEquals(byteArrayOf(0x1B, 'b'.code.toByte()), bytes(Key.B, alt = true, ch = 'b'.code))
    }

    @Test
    fun specialKeysUseKeyHandler() {
        assertArrayEquals("\r".toByteArray(), bytes(Key.Enter))
        assertArrayEquals("\t".toByteArray(), bytes(Key.Tab))
        assertArrayEquals(byteArrayOf(0x7F), bytes(Key.Backspace))
        assertArrayEquals("\u001B[A".toByteArray(), bytes(Key.DirectionUp))
        assertArrayEquals("\u001BOP".toByteArray(), bytes(Key.F1))
        // Cursor-application mode switches arrows to SS3 forms via KeyHandler.
        assertArrayEquals("\u001BOA".toByteArray(), bytes(Key.DirectionUp, cursorApp = true))
    }

    @Test
    fun modifierPressWithJunkCodePointIsDropped() {
        // Robot/X11 shift press reports U+FFFF; it must not reach the PTY as a character.
        assertNull(bytes(Key.ShiftLeft, shift = true, ch = 0xFFFF))
        assertNull(bytes(Key.ShiftLeft, shift = true, ch = 'a'.code))
    }

    @Test
    fun undefinedCodePointFallsBackToUsLayoutForShiftedPunctuation() {
        // Xvfb XKB reports U+FFFF for Shift+Backslash; the PTY must still receive '|'.
        assertArrayEquals("|".toByteArray(), bytes(Key.Backslash, shift = true, ch = 0xFFFF))
        assertArrayEquals("_".toByteArray(), bytes(Key.Minus, shift = true, ch = 0xFFFF))
        assertArrayEquals("@".toByteArray(), bytes(Key.Two, shift = true, ch = 0xFFFF))
        assertArrayEquals("a".toByteArray(), bytes(Key.A, ch = 0xFFFF))
    }

    @Test
    fun bareModifiersAreNotClaimed() {
        assertNull(bytes(Key.CtrlLeft))
        assertNull(bytes(Key.ShiftLeft))
        assertNull(bytes(Key.AltLeft))
    }
}
