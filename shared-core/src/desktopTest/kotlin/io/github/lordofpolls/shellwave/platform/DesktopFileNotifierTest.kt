package io.github.lordofpolls.shellwave.platform

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** T041: capped reads, NamedFileBytes equality, and notifier focus suppression. */
class DesktopFileNotifierTest {

    @Test
    fun readCappedHonoursCap() {
        assertArrayEquals("abc".toByteArray(), readCapped(ByteArrayInputStream("abc".toByteArray()), 3))
        assertNull(readCapped(ByteArrayInputStream("abcd".toByteArray()), 3))
        assertArrayEquals(ByteArray(0), readCapped(ByteArrayInputStream(ByteArray(0)), 3))
        assertNull(readCapped(ByteArrayInputStream("x".toByteArray()), -1))
    }

    @Test
    fun namedFileBytesEqualityIsContentBased() {
        assertEquals(
            NamedFileBytes("a.txt", byteArrayOf(1, 2, 3)),
            NamedFileBytes("a.txt", byteArrayOf(1, 2, 3)),
        )
    }

    @Test
    fun notifierSuppressesWhileFocusedAndUsesArgvWhenNot() {
        val calls = mutableListOf<List<String>>()
        val focused = DesktopPlatformNotifier(
            isWindowFocused = { true },
            runCommand = { calls += it; true },
        )
        focused.notifySessionAlert(1L, "Done", "build finished", hostId = 9L)
        assertTrue("focused window must suppress", calls.isEmpty())

        val unfocused = DesktopPlatformNotifier(
            isWindowFocused = { false },
            runCommand = { calls += it; true },
        )
        unfocused.notifyAgentState(2L, "Agent needs input", "Approve? $(touch /tmp/pwned)")
        assertEquals(1, calls.size)
        assertEquals("notify-send", calls[0][0])
        assertEquals("--app-name=ShellSurge", calls[0][1])
        // Title/body travel as single argv entries — never through a shell.
        assertEquals("Agent needs input", calls[0][2])
        assertEquals("Approve? $(touch /tmp/pwned)", calls[0][3])
    }
}
