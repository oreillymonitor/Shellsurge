package io.github.lordofpolls.shellwave.terminal

import com.termux.terminal.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalGesturesTest {
    @Test
    fun `drag travel splits into whole rows plus a carried remainder in both directions`() {
        assertEquals(1 to 5f, dragRows(25f, 20))
        assertEquals(-2 to -3f, dragRows(-43f, 20))
        assertEquals(0 to 19f, dragRows(19f, 20))
    }

    @Test
    fun `finger moving down wheels up, matching the local scrollback direction`() {
        assertEquals(TerminalEmulator.MOUSE_WHEELUP_BUTTON, wheelButton(1))
        assertEquals(TerminalEmulator.MOUSE_WHEELDOWN_BUTTON, wheelButton(-1))
    }

    @Test
    fun `default mouse wheel cell targets interior scrollbox across desktop, phone, and small grids`() {
        // Desktop layouts
        assertEquals(40 to 16, defaultMouseWheelCell(80, 40))
        assertEquals(40 to 9, defaultMouseWheelCell(80, 24))

        // Phone with IME open
        assertEquals(25 to 6, defaultMouseWheelCell(50, 16))
        assertEquals(20 to 4, defaultMouseWheelCell(40, 12))

        // Small edge grids
        assertEquals(10 to 2, defaultMouseWheelCell(20, 3))
        assertEquals(10 to 1, defaultMouseWheelCell(20, 2))
        assertEquals(1 to 1, defaultMouseWheelCell(1, 1))
        assertEquals(1 to 1, defaultMouseWheelCell(0, 0))
    }
}
