package io.github.lordofpolls.shellwave.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopDisplayScaleTest {

    @Test
    fun parseXftDpiHandlesStandardDecimalMissingAndGarbageInput() {
        assertEquals(
            192.0,
            DesktopDisplayScale.parseXftDpi("Xcursor.size:\t48\nXft.dpi:\t192\nXft.hinting:\t1\n")!!,
            0.001,
        )
        assertEquals(
            144.5,
            DesktopDisplayScale.parseXftDpi("Xft.dpi: 144.5\n")!!,
            0.001,
        )
        assertNull(DesktopDisplayScale.parseXftDpi("Xcursor.size:\t24\nXft.antialias:\t1\n"))
        assertNull(DesktopDisplayScale.parseXftDpi("Xft.dpi: not-a-number\n"))
        assertNull(DesktopDisplayScale.parseXftDpi(""))
    }

    @Test
    fun resolveBootUiScaleHandlesEgpuWorkDockOverridesAndGdkScale() {
        // Home eGPU + xwayland-native-scaling: Xft.dpi = 192 -> 2x
        assertEquals(
            "2",
            DesktopDisplayScale.resolveBootUiScale(
                explicitSystemProp = null,
                prefsScale = "AUTO",
                envScale = null,
                gdkScale = null,
                xftDpiProvider = { 192.0 },
            ),
        )
        // Work dock: Xft.dpi = 96 -> null (leave default 1x)
        assertNull(
            DesktopDisplayScale.resolveBootUiScale(
                explicitSystemProp = null,
                prefsScale = "AUTO",
                envScale = null,
                gdkScale = null,
                xftDpiProvider = { 96.0 },
            ),
        )
        // Fractional DPI steps
        assertEquals(
            "1.75",
            DesktopDisplayScale.resolveBootUiScale(null, null, null, null) { 168.0 },
        )
        assertEquals(
            "1.5",
            DesktopDisplayScale.resolveBootUiScale(null, null, null, null) { 144.0 },
        )
        // GDK_SCALE=2 already scales OpenJDK: skip Xft.dpi so we never double-scale
        assertNull(
            DesktopDisplayScale.resolveBootUiScale(
                explicitSystemProp = null,
                prefsScale = "AUTO",
                envScale = null,
                gdkScale = "2",
                xftDpiProvider = { 192.0 },
            ),
        )
        // Explicit prefs.json scale overrides Xft.dpi and env var
        assertEquals(
            "1.5",
            DesktopDisplayScale.resolveBootUiScale(
                explicitSystemProp = null,
                prefsScale = "1.5",
                envScale = "1.25",
                gdkScale = null,
                xftDpiProvider = { 192.0 },
            ),
        )
        // Explicit -Dsun.java2d.uiScale overrides everything
        assertNull(
            DesktopDisplayScale.resolveBootUiScale(
                explicitSystemProp = "1.25",
                prefsScale = "1.5",
                envScale = "2",
                gdkScale = null,
                xftDpiProvider = { 192.0 },
            ),
        )
    }

    @Test
    fun resolveAbsoluteExecutableRejectsRelativeCandidates() {
        assertNull(
            DesktopDisplayScale.resolveAbsoluteExecutable(
                preferred = listOf("relative/xrdb"),
                pathEnv = ".",
                name = "xrdb",
            ),
        )
    }
}
