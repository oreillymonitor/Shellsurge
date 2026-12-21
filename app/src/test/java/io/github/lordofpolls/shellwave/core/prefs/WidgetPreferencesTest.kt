package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.AndroidKeyValueStore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetPreferencesTest {

    private val prefs = FakeSharedPreferences()
    private val store = AndroidKeyValueStore(prefs)

    @Test
    fun `a fresh install has no WOL tile host`() {
        assertNull(WidgetPreferences.wolTileHostId(store))
    }

    @Test
    fun `setting and reading round-trips`() {
        WidgetPreferences.setWolTileHostId(store, 7L)
        assertEquals(7L, WidgetPreferences.wolTileHostId(store))
    }

    @Test
    fun `setting null clears the host`() {
        WidgetPreferences.setWolTileHostId(store, 7L)
        WidgetPreferences.setWolTileHostId(store, null)
        assertNull(WidgetPreferences.wolTileHostId(store))
    }

    /** The two ids share one prefs file and the same `-1L` sentinel. */
    @Test
    fun `setting the WOL host doesn't disturb the QS tile script`() {
        WidgetPreferences.setQsTileScriptId(store, 3L)
        WidgetPreferences.setWolTileHostId(store, 7L)
        assertEquals(3L, WidgetPreferences.qsTileScriptId(store))
        assertEquals(7L, WidgetPreferences.wolTileHostId(store))
    }
}
