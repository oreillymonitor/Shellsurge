package io.github.lordofpolls.shellwave.platform

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        val prior = clipboard.pasteText()
        val probe = "shellsurge-clipboard-probe-${System.nanoTime()}"
        try {
            clipboard.copyText("test", probe)
            assertEquals(probe, clipboard.pasteText())
            // Primary selection is independent of the clipboard; a live desktop may already hold
            // unrelated X11 PRIMARY text, so assert the probe did not leak into PRIMARY.
            assertNotEquals(probe, clipboard.pastePrimarySelection())
        } finally {
            if (prior != null) {
                clipboard.copyText("restore", prior)
            }
        }
    }

    @Test
    fun appearanceProviderAlwaysYieldsAValue() {
        val provider = DesktopSystemAppearanceProvider { null }
        assertNotNull(provider.isSystemDark.value)
        assertNull(provider.systemAccentColorArgb.value)
    }

    @Test
    fun accentParsersHandlePortalGnomeAndKdeFormats() {
        // XDG Desktop Portal ReadOne & Read formats
        assertEquals(
            0xFF3584E4.toInt(),
            DesktopSystemAppearanceProvider.parsePortalAccentRgb("(<(0.207843, 0.517647, 0.894118)>,)"),
        )
        assertEquals(
            0xFF9141AC.toInt(),
            DesktopSystemAppearanceProvider.parsePortalAccentRgb("(0.5686, 0.2549, 0.6745)"),
        )
        assertNull(DesktopSystemAppearanceProvider.parsePortalAccentRgb("(1.5, 0.0, 0.0)"))
        assertNull(DesktopSystemAppearanceProvider.parsePortalAccentRgb("Error: NotFound"))

        // GNOME gsettings accent names (all 9 official accents)
        assertEquals(0xFF3584E4.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'blue'\n"))
        assertEquals(0xFF2190A4.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'teal'"))
        assertEquals(0xFF3A944A.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'green'"))
        assertEquals(0xFFC88800.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'yellow'"))
        assertEquals(0xFFED5B00.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'orange'"))
        assertEquals(0xFFE62D42.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'red'"))
        assertEquals(0xFFD56199.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'pink'"))
        assertEquals(0xFF9141AC.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("'purple'"))
        assertEquals(0xFF6F8396.toInt(), DesktopSystemAppearanceProvider.parseGnomeAccentName("\"slate\""))
        assertNull(DesktopSystemAppearanceProvider.parseGnomeAccentName("'unknown'"))

        // KDE kdeglobals AccentColor
        assertEquals(0xFF3DAEE9.toInt(), DesktopSystemAppearanceProvider.parseKdeAccentRgb("61,174,233\n"))
        assertNull(DesktopSystemAppearanceProvider.parseKdeAccentRgb("300,0,0"))
        assertNull(DesktopSystemAppearanceProvider.parseKdeAccentRgb("61,174"))
    }

    @Test
    fun accentDetectionPrefersPortalOverGnomeOverKde() {
        val allPresent = DesktopSystemAppearanceProvider { cmd ->
            when {
                cmd.contains("org.freedesktop.portal.Settings.ReadOne") -> "(<(0.9, 0.1, 0.2)>,)"
                cmd.contains("gsettings") -> "'green'"
                cmd.contains("kreadconfig6") -> "61,174,233"
                else -> null
            }
        }
        assertEquals(
            DesktopSystemAppearanceProvider.parsePortalAccentRgb("(<(0.9, 0.1, 0.2)>,)"),
            allPresent.systemAccentColorArgb.value,
        )

        val gnomeFallback = DesktopSystemAppearanceProvider { cmd ->
            when {
                cmd.contains("gsettings") && cmd.contains("accent-color") -> "'purple'"
                cmd.contains("kreadconfig6") -> "61,174,233"
                else -> null
            }
        }
        assertEquals(0xFF9141AC.toInt(), gnomeFallback.systemAccentColorArgb.value)

        val kdeFallback = DesktopSystemAppearanceProvider { cmd ->
            if (cmd.contains("kreadconfig6") && cmd.contains("AccentColor")) "61,174,233" else null
        }
        assertEquals(0xFF3DAEE9.toInt(), kdeFallback.systemAccentColorArgb.value)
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
