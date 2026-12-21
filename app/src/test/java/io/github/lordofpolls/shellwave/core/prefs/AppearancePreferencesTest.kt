package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.AndroidKeyValueStore

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearancePreferencesTest {

    private val prefs = FakeSharedPreferences()
    private val store = AndroidKeyValueStore(prefs)

    @Test
    fun `a fresh install is dynamic`() {
        assertEquals(ColourTheme.DYNAMIC, AppearancePreferences.getColourTheme(store))
    }

    /** Upgraders who had switched dynamic colour off must not be silently reset. */
    @Test
    fun `the legacy boolean maps to schematic`() {
        prefs.edit().putBoolean("dynamic_color", false).apply()
        assertEquals(ColourTheme.SCHEMATIC, AppearancePreferences.getColourTheme(store))
    }

    @Test
    fun `an explicit choice beats the legacy boolean`() {
        prefs.edit().putBoolean("dynamic_color", false).apply()
        AppearancePreferences.setColourTheme(store, ColourTheme.NOTHING)
        assertEquals(ColourTheme.NOTHING, AppearancePreferences.getColourTheme(store))
    }

    @Test
    fun `amber and phosphor themes persist cleanly`() {
        AppearancePreferences.setColourTheme(store, ColourTheme.AMBER)
        assertEquals(ColourTheme.AMBER, AppearancePreferences.getColourTheme(store))

        AppearancePreferences.setColourTheme(store, ColourTheme.PHOSPHOR)
        assertEquals(ColourTheme.PHOSPHOR, AppearancePreferences.getColourTheme(store))
    }
}
