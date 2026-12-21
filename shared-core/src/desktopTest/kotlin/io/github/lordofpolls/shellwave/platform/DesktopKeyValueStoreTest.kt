package io.github.lordofpolls.shellwave.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Desktop prefs store (T010): round-trip, defaults, removal, and on-disk JSON shape. */
class DesktopKeyValueStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun roundTripsAllTypesAndPersistsAcrossInstances() {
        val file = File(tmp.root, "shellsurge/prefs.json")
        val store = DesktopKeyValueStore(file)

        assertEquals("fallback", store.getString("missing", "fallback"))
        assertEquals(42, store.getInt("missingInt", 42))
        assertEquals(true, store.getBoolean("missingBool", true))
        assertEquals(7L, store.getLong("missingLong", 7L))

        store.putString("name", "nas")
        store.putInt("port", 2222)
        store.putBoolean("resilient", true)
        store.putLong("lastConnectedAt", 1_700_000_000_000L)

        val reopened = DesktopKeyValueStore(file)
        assertEquals("nas", reopened.getString("name", null))
        assertEquals(2222, reopened.getInt("port", 0))
        assertTrue(reopened.getBoolean("resilient", false))
        assertEquals(1_700_000_000_000L, reopened.getLong("lastConnectedAt", 0L))

        // On disk it is one JSON object; no temp file is left behind.
        val text = file.readText()
        assertTrue(text.contains("\"name\""))
        assertFalse(File(tmp.root, "shellsurge/prefs.json.tmp").exists())

        reopened.putString("name", null)
        assertEquals(null, reopened.getString("name", null))
        reopened.remove("port")
        assertEquals(0, reopened.getInt("port", 0))
        reopened.clear()
        assertEquals(0L, reopened.getLong("lastConnectedAt", 0L))
    }
}
