package io.github.lordofpolls.shellwave.desktop

import android.view.KeyEvent as AndroidKeyEvent
import io.github.lordofpolls.shellwave.desktop.ui.DEFAULT_QUICK_BAR_KEYS
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarKeyType
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarOutput
import io.github.lordofpolls.shellwave.desktop.ui.decodeQuickBarKeys
import io.github.lordofpolls.shellwave.desktop.ui.quickBarRows
import io.github.lordofpolls.shellwave.desktop.ui.quickBarSpecialOutput
import io.github.lordofpolls.shellwave.desktop.ui.quickBarTextBytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android-parity checks for the desktop quick bar: the latch one-shot rule, the PgUp/PgDn
 * scrollback gate, and the `keysJson` wire format Android's org.json encoder writes.
 */
class DesktopQuickBarTest {

    // ---- sendText: SessionsScreen.kt:1198-1217 -------------------------------------------

    @Test
    fun textConsumesCtrlLatchOnFirstCharacterOnly() {
        // Ctrl+C: the latch applies to the first char; the rest pass through.
        assertArrayEquals(byteArrayOf(3), quickBarTextBytes("c", ctrlLatched = true, altLatched = false))
        assertArrayEquals(byteArrayOf(3, 'a'.code.toByte()), quickBarTextBytes("ca", true, false))
        // Not a letter: Android's ctrlCode leaves it alone.
        assertArrayEquals("1".toByteArray(), quickBarTextBytes("1", true, false))
    }

    @Test
    fun textConsumesAltLatchAsEscPrefix() {
        assertArrayEquals("\u001Bb".toByteArray(), quickBarTextBytes("b", false, true))
        // Alt does not apply per-character: the whole batch is one prefixed key.
        assertArrayEquals("\u001Bbc".toByteArray(), quickBarTextBytes("bc", false, true))
    }

    @Test
    fun textNewlinesBecomeCarriageReturns() {
        assertArrayEquals("a\rb".toByteArray(), quickBarTextBytes("a\nb", false, false))
    }

    // ---- sendSpecialKey: SessionsScreen.kt:1220-1249 -----------------------------------

    @Test
    fun pgUpDownScrollsOnlyWhenUnlatchedAndPrimaryBuffer() {
        assertEquals(
            QuickBarOutput.Scroll(-10),
            quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_PAGE_UP, false, false, false, false, mouseTracking = false, altBuffer = false),
        )
        assertEquals(
            QuickBarOutput.Scroll(10),
            quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_PAGE_DOWN, false, false, false, false, mouseTracking = false, altBuffer = false),
        )
        // Any of the three gates closed and it goes to the PTY instead.
        assertTrue(
            quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_PAGE_UP, true, false, false, false, mouseTracking = false, altBuffer = false)
                is QuickBarOutput.Bytes
        )
        assertTrue(
            quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_PAGE_UP, false, false, false, false, mouseTracking = true, altBuffer = false)
                is QuickBarOutput.Bytes
        )
        assertTrue(
            quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_PAGE_UP, false, false, false, false, mouseTracking = false, altBuffer = true)
                is QuickBarOutput.Bytes
        )
    }

    @Test
    fun latchModeReachesKeyHandler() {
        // Latched Ctrl + Esc is the CSI form of Escape (KeyHandler's ctrl branch), not bare ESC.
        val latched = quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_ESCAPE, true, false, false, false, false, false)
        assertTrue(latched is QuickBarOutput.Bytes)
        assertArrayEquals("\u001B".toByteArray(), (latched as QuickBarOutput.Bytes).bytes)
        // Cursor-application mode flips arrows to SS3, exactly like the physical-key path.
        val arrowApp = quickBarSpecialOutput(AndroidKeyEvent.KEYCODE_DPAD_UP, false, false, cursorApp = true, keypadApp = false, mouseTracking = false, altBuffer = false)
        assertArrayEquals("\u001BOA".toByteArray(), (arrowApp as QuickBarOutput.Bytes).bytes)
    }

    // ---- keysJson: KeyBarLayoutModel's org.json shape -----------------------------------

    @Test
    fun decodesAndroidEncodedLayoutsIncludingMacros() {
        // The literal bytes Android's JSONObject.put writes for a custom macro layout.
        val androidJson =
            """[{"label":"Go","type":"MACRO","keyCode":0,"macroText":"git status\n"},{"label":"Esc","type":"SPECIAL","keyCode":111,"macroText":""}]"""
        val keys = decodeQuickBarKeys(androidJson)
        assertEquals(2, keys.size)
        assertEquals(QuickBarKeyType.MACRO, keys[0].type)
        assertEquals("git status\n", keys[0].macroText)
        assertEquals(AndroidKeyEvent.KEYCODE_ESCAPE, keys[1].keyCode)
    }

    @Test
    fun corruptOrBlankRowsDegradeToDefaultKeys() {
        assertEquals(DEFAULT_QUICK_BAR_KEYS, decodeQuickBarKeys(""))
        assertEquals(DEFAULT_QUICK_BAR_KEYS, decodeQuickBarKeys("not json at all"))
        assertEquals(DEFAULT_QUICK_BAR_KEYS, decodeQuickBarKeys("""[{"label":"x"}"""))
    }

    @Test
    fun storedCursorClusterExpandsToFourArrows() {
        val keys = decodeQuickBarKeys(
            """[{"label":"Arrows","type":"CURSOR_CLUSTER","keyCode":0,"macroText":""}]"""
        )
        assertEquals(4, keys.size)
        assertEquals(
            listOf(AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT),
            keys.map { it.keyCode },
        )
    }

    @Test
    fun rowsValidateToOneOrTwo() {
        assertEquals(1, quickBarRows(0))
        assertEquals(1, quickBarRows(1))
        assertEquals(2, quickBarRows(2))
        assertEquals(1, quickBarRows(99))
    }
}
