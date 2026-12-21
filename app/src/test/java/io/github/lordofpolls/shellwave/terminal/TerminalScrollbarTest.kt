package io.github.lordofpolls.shellwave.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalScrollbarTest {

    @Test
    fun `thumb is the visible fraction of the track within the bounds`() {
        // 1000px track, a fifth visible: 200px, above the 48dp-at-420dpi minimum (126px).
        assertEquals(200f, scrollbarThumbHeightPx(1000f, 0.2f, 126f), 0.001f)
    }

    @Test
    fun `thumb never exceeds three quarters of the track`() {
        assertEquals(750f, scrollbarThumbHeightPx(1000f, 1f, 126f), 0.001f)
    }

    @Test
    fun `short track does not throw when the minimum thumb exceeds the maximum`() {
        // The reported landscape crash: 48dp minimum thumb is 126px at 420dpi, but a 152px
        // track (landscape with the IME up, mid-rotation) caps the thumb at 114px.
        assertEquals(114f, scrollbarThumbHeightPx(152f, 0.2f, 126f), 0.001f)
    }
}
