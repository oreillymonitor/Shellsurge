package io.github.lordofpolls.shellwave.platform

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopPlatformServicesTest {
    @Test
    fun linkOpenerRejectsNonHttpSchemesWithoutLaunching() = runBlocking {
        val opener = DesktopPlatformLinkOpener()
        assertFalse(opener.openExternalUrl("file:///etc/passwd"))
        assertFalse(opener.openExternalUrl("ssh://user@host"))
        assertFalse(opener.openExternalUrl("javascript:alert(1)"))
    }

    @Test
    fun clipboardRoundTripsWhenDisplayAvailable() {
        val clipboard = DesktopPlatformClipboard()
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            // CI/headless: paste must degrade to null, never throw.
            assertNull(clipboard.pasteText())
            assertNull(clipboard.pastePrimarySelection())
            return
        }
        clipboard.copyText("test", "shellsurge-clipboard-probe")
        assertEquals("shellsurge-clipboard-probe", clipboard.pasteText())
        assertNull(clipboard.pastePrimarySelection())
    }

    @Test
    fun appearanceProviderAlwaysYieldsAValue() {
        val provider = DesktopSystemAppearanceProvider()
        assertNotNull(provider.isSystemDark.value)
        assertNull(provider.systemAccentColorArgb.value)
    }

    @Test
    fun runCommandWithTimeoutAbortsHangingProcess() {
        val start = System.nanoTime()
        val result = runCommandWithTimeout("sh", "-c", "sleep 10", timeoutMs = 200L)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertNull(result)
        assertFalse("Expected timeout well under 5s, took ${elapsedMs}ms", elapsedMs > 5_000L)
    }
}
