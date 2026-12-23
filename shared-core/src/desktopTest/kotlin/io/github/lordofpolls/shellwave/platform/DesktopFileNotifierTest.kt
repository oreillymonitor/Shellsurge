package io.github.lordofpolls.shellwave.platform

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun readCappedHandlesUnboundedAndZeroCaps() {
        // Regression: production passes Long.MAX_VALUE ("no cap"); the old cap+1 allocation
        // overflowed to Int.MIN_VALUE and threw NegativeArraySizeException.
        val payload = ByteArray(20_000) { (it % 251).toByte() }
        assertArrayEquals(payload, readCapped(ByteArrayInputStream(payload), Long.MAX_VALUE))
        assertArrayEquals(payload, readCapped(ByteArrayInputStream(payload), Int.MAX_VALUE.toLong()))
        assertArrayEquals(
            "abc".toByteArray(),
            readCapped(ByteArrayInputStream("abc".toByteArray()), Long.MAX_VALUE),
        )
        assertArrayEquals(ByteArray(0), readCapped(ByteArrayInputStream(ByteArray(0)), Long.MAX_VALUE))
        // Zero cap: only an empty stream fits.
        assertArrayEquals(ByteArray(0), readCapped(ByteArrayInputStream(ByteArray(0)), 0))
        assertNull(readCapped(ByteArrayInputStream("x".toByteArray()), 0))
    }

    @Test
    fun namedFileBytesEqualityIsContentBased() {
        val a = NamedFileBytes("a.txt", byteArrayOf(1, 2, 3))
        val aCopy = NamedFileBytes("a.txt", byteArrayOf(1, 2, 3))
        val diffBytes = NamedFileBytes("a.txt", byteArrayOf(1, 2, 4))
        val diffName = NamedFileBytes("b.txt", byteArrayOf(1, 2, 3))

        assertEquals(a, aCopy)
        assertEquals(a.hashCode(), aCopy.hashCode())
        assertNotEquals(a, diffBytes)
        assertNotEquals(a, diffName)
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

    @Test
    fun notifyDesktopRichPassesUrgencyCriticalAndCanBypassFocus() {
        val calls = mutableListOf<List<String>>()
        val focused = DesktopPlatformNotifier(
            isWindowFocused = { true },
            runCommand = { calls += it; true },
        )
        assertTrue(
            focused.notifyDesktopRich(
                title = "Approval required",
                body = "web-01",
                urgent = true,
                bypassFocusCheck = true,
                playSound = false,
            ),
        )
        assertEquals(1, calls.size)
        assertEquals(
            listOf("notify-send", "--app-name=ShellSurge", "--urgency=critical", "Approval required", "web-01"),
            calls[0],
        )
    }
}
