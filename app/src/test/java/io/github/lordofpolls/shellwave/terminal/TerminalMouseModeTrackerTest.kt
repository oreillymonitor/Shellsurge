package io.github.lordofpolls.shellwave.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMouseModeTrackerTest {

    @Test
    fun `tracks opencode DECSET 1003 and 1006 enable and disable`() {
        val tracker = TerminalMouseModeTracker()
        assertFalse(tracker.snapshot().isMouseTrackingActive)

        val enableBytes = "\u001B[?1003h\u001B[?1006h".toByteArray(Charsets.UTF_8)
        tracker.scan(enableBytes)

        val enabled = tracker.snapshot()
        assertEquals(1003, enabled.activeTrackingMode)
        assertTrue(enabled.sgrEncoding)
        assertTrue(enabled.isMouseTrackingActive)

        val disableBytes = "\u001B[?1003l\u001B[?1006l".toByteArray(Charsets.UTF_8)
        tracker.scan(disableBytes)

        val disabled = tracker.snapshot()
        assertEquals(0, disabled.activeTrackingMode)
        assertFalse(disabled.sgrEncoding)
        assertFalse(disabled.isMouseTrackingActive)
    }

    @Test
    fun `handles multi-parameter DECSET and DECRST sequences`() {
        val tracker = TerminalMouseModeTracker()
        tracker.scan("\u001B[?1000;1002;1003;1006h".toByteArray(Charsets.UTF_8))

        val enabled = tracker.snapshot()
        assertEquals(1003, enabled.activeTrackingMode)
        assertTrue(enabled.sgrEncoding)
        assertTrue(enabled.isMouseTrackingActive)

        tracker.scan("\u001B[?1003;1006l".toByteArray(Charsets.UTF_8))
        val disabled = tracker.snapshot()
        assertEquals(0, disabled.activeTrackingMode)
        assertFalse(disabled.sgrEncoding)
        assertFalse(disabled.isMouseTrackingActive)
    }

    @Test
    fun `enforces mutually exclusive xterm mouse tracking semantics`() {
        val tracker = TerminalMouseModeTracker()
        tracker.scan("\u001B[?1000h".toByteArray(Charsets.UTF_8))
        assertEquals(1000, tracker.snapshot().activeTrackingMode)

        // Resetting 1003 while 1000 is active must preserve 1000.
        tracker.scan("\u001B[?1003l".toByteArray(Charsets.UTF_8))
        assertEquals(1000, tracker.snapshot().activeTrackingMode)
        assertTrue(tracker.snapshot().isMouseTrackingActive)

        // Enabling 1002 replaces 1000, then enabling 1003 replaces 1002.
        tracker.scan("\u001B[?1002h".toByteArray(Charsets.UTF_8))
        assertEquals(1002, tracker.snapshot().activeTrackingMode)
        tracker.scan("\u001B[?1003h".toByteArray(Charsets.UTF_8))
        assertEquals(1003, tracker.snapshot().activeTrackingMode)

        // Resetting 1003 clears tracking back to 0.
        tracker.scan("\u001B[?1003l".toByteArray(Charsets.UTF_8))
        assertEquals(0, tracker.snapshot().activeTrackingMode)
        assertFalse(tracker.snapshot().isMouseTrackingActive)
    }

    @Test
    fun `handles arbitrary chunk boundaries across ESC, CSI, params, and final bytes`() {
        val tracker = TerminalMouseModeTracker()
        val payload = "banner\u001B[?1003;1006hrendered text\u001B[?1007h".toByteArray(Charsets.UTF_8)

        var offset = 0
        while (offset < payload.size) {
            val end = (offset + 2).coerceAtMost(payload.size)
            tracker.scan(payload.copyOfRange(offset, end))
            offset = end
        }

        val state = tracker.snapshot()
        assertEquals(1003, state.activeTrackingMode)
        assertTrue(state.sgrEncoding)
        assertTrue(state.altScrollMode)
        assertTrue(state.isMouseTrackingActive)
    }

    @Test
    fun `ignores sequences embedded in OSC or DCS strings and DECRQM queries`() {
        val tracker = TerminalMouseModeTracker()
        val payload = (
            "\u001B]0;title \u001B[?1003h\u0007" +
                "\u001BPq\u001B[?1003h\u001B\\" +
                "\u001B[?1003\$p"
            ).toByteArray(Charsets.UTF_8)
        tracker.scan(payload)

        val state = tracker.snapshot()
        assertEquals(0, state.activeTrackingMode)
        assertFalse(state.sgrEncoding)
        assertFalse(state.altScrollMode)
        assertFalse(state.isMouseTrackingActive)
    }

    @Test
    fun `supports save restore, alt scroll 1007, RIS, DECSTR, and clear`() {
        val tracker = TerminalMouseModeTracker()
        tracker.scan("\u001B[?1003;1006;1007h".toByteArray(Charsets.UTF_8))
        tracker.scan("\u001B[?1003;1006;1007s".toByteArray(Charsets.UTF_8))
        tracker.scan("\u001B[?1003;1006;1007l".toByteArray(Charsets.UTF_8))
        assertFalse(tracker.snapshot().isMouseTrackingActive)
        assertFalse(tracker.snapshot().sgrEncoding)
        assertFalse(tracker.snapshot().altScrollMode)

        tracker.scan("\u001B[?1003;1006;1007r".toByteArray(Charsets.UTF_8))
        assertEquals(1003, tracker.snapshot().activeTrackingMode)
        assertTrue(tracker.snapshot().sgrEncoding)
        assertTrue(tracker.snapshot().altScrollMode)

        // DECSTR soft reset clears active and saved modes.
        tracker.scan("\u001B[!p".toByteArray(Charsets.UTF_8))
        assertEquals(TerminalMouseModeState(), tracker.snapshot())

        // Re-enable then RIS hard reset.
        tracker.scan("\u001B[?1002;1006h".toByteArray(Charsets.UTF_8))
        assertTrue(tracker.snapshot().isMouseTrackingActive)
        tracker.scan("\u001Bc".toByteArray(Charsets.UTF_8))
        assertEquals(TerminalMouseModeState(), tracker.snapshot())

        // Re-enable then clear().
        tracker.scan("\u001B[?1003h".toByteArray(Charsets.UTF_8))
        assertTrue(tracker.snapshot().isMouseTrackingActive)
        tracker.clear()
        assertEquals(TerminalMouseModeState(), tracker.snapshot())
    }
}
