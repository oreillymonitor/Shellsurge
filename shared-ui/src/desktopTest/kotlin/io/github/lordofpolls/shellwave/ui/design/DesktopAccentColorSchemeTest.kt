package io.github.lordofpolls.shellwave.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopAccentColorSchemeTest {

    @Test
    fun generatesDistinctDarkAndLightSchemesFromSystemAccent() {
        val schematicDarkPrimary = Color(0xFFA3E635)
        val purpleDark = desktopAccentColorScheme(0xFF9141AC.toInt(), darkTheme = true)
        val blueDark = desktopAccentColorScheme(0xFF3584E4.toInt(), darkTheme = true)
        val purpleLight = desktopAccentColorScheme(0xFF9141AC.toInt(), darkTheme = false)

        // Distinct from Schematic lime and from each other.
        assertNotEquals(schematicDarkPrimary, purpleDark.primary)
        assertNotEquals(schematicDarkPrimary, blueDark.primary)
        assertNotEquals(purpleDark.primary, blueDark.primary)

        // Dark surfaces stay dark, light surfaces stay light.
        assertTrue("Expected dark background, got ${purpleDark.background.luminance()}", purpleDark.background.luminance() < 0.2f)
        assertTrue("Expected light background, got ${purpleLight.background.luminance()}", purpleLight.background.luminance() > 0.85f)

        // Readable contrast between primary and onPrimary.
        assertTrue(purpleDark.primary.luminance() > purpleDark.onPrimary.luminance() + 0.25f)
        assertTrue(purpleLight.onPrimary.luminance() > purpleLight.primary.luminance() + 0.4f)
    }
}
