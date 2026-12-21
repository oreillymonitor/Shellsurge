package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.AndroidKeyValueStore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPreferencesTest {

    private val prefs = FakeSharedPreferences()
    private val store = AndroidKeyValueStore(prefs)

    @Test
    fun `defaults match expected initial settings`() {
        assertTrue(NotificationPreferences.isCommandNotifyEnabled(store))
        assertEquals(NotificationFilter.ALL, NotificationPreferences.getNotificationFilter(store))
        assertEquals(OutputIdleDelay.NORMAL_5S, NotificationPreferences.getIdleDelay(store))
        assertFalse(NotificationPreferences.isNotifyOnActiveTab(store))
        assertTrue(NotificationPreferences.isAutoDigestOnReturn(store))
    }

    @Test
    fun `round trips persisted notification preferences`() {
        NotificationPreferences.setCommandNotifyEnabled(store, false)
        NotificationPreferences.setNotificationFilter(store, NotificationFilter.IMPORTANT_ONLY)
        NotificationPreferences.setIdleDelay(store, OutputIdleDelay.EXPLICIT_ONLY)
        NotificationPreferences.setNotifyOnActiveTab(store, true)
        NotificationPreferences.setAutoDigestOnReturn(store, false)

        assertFalse(NotificationPreferences.isCommandNotifyEnabled(store))
        assertEquals(NotificationFilter.IMPORTANT_ONLY, NotificationPreferences.getNotificationFilter(store))
        assertEquals(OutputIdleDelay.EXPLICIT_ONLY, NotificationPreferences.getIdleDelay(store))
        assertTrue(NotificationPreferences.isNotifyOnActiveTab(store))
        assertFalse(NotificationPreferences.isAutoDigestOnReturn(store))
    }

    @Test
    fun `shouldNotifyForOutcome filters by urgency tier`() {
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.ALL, isResponseNeeded = false, isError = false))
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.ALL, isResponseNeeded = false, isError = true))
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.ALL, isResponseNeeded = true, isError = false))

        assertFalse(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.IMPORTANT_ONLY, isResponseNeeded = false, isError = false))
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.IMPORTANT_ONLY, isResponseNeeded = false, isError = true))
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.IMPORTANT_ONLY, isResponseNeeded = true, isError = false))

        assertFalse(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.APPROVALS_ONLY, isResponseNeeded = false, isError = false))
        assertFalse(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.APPROVALS_ONLY, isResponseNeeded = false, isError = true))
        assertTrue(NotificationPreferences.shouldNotifyForOutcome(NotificationFilter.APPROVALS_ONLY, isResponseNeeded = true, isError = false))
    }
}
