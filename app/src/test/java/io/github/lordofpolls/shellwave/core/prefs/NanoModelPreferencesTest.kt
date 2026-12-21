package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.AndroidKeyValueStore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NanoModelPreferencesTest {

    private val prefs = FakeSharedPreferences()
    private val store = AndroidKeyValueStore(prefs)

    @Test
    fun `defaults use Full tier, Stable channel, thinking off, warmup on`() {
        assertEquals(NanoModelTier.FULL, NanoModelPreferences.getModelTier(store))
        assertEquals(NanoReleaseChannel.STABLE, NanoModelPreferences.getReleaseChannel(store))
        assertFalse(NanoModelPreferences.isThinkingModeEnabled(store))
        assertTrue(NanoModelPreferences.isWarmupEnabled(store))
    }

    @Test
    fun `round trips persisted Nano preferences`() {
        NanoModelPreferences.setModelTier(store, NanoModelTier.FAST)
        NanoModelPreferences.setReleaseChannel(store, NanoReleaseChannel.PREVIEW)
        NanoModelPreferences.setThinkingModeEnabled(store, true)
        NanoModelPreferences.setWarmupEnabled(store, false)

        assertEquals(NanoModelTier.FAST, NanoModelPreferences.getModelTier(store))
        assertEquals(NanoReleaseChannel.PREVIEW, NanoModelPreferences.getReleaseChannel(store))
        assertTrue(NanoModelPreferences.isThinkingModeEnabled(store))
        assertFalse(NanoModelPreferences.isWarmupEnabled(store))
    }
}
