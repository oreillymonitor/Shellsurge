package io.github.lordofpolls.shellwave.ssh

import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmuxSessionNameTest {

    private fun host(
        id: Long,
        hostname: String = "dev.local",
        port: Int = 22,
        resilientSession: Boolean = true,
        tmuxSessionName: String? = null,
    ) = HostEntity(
        id = id,
        label = "host-$id",
        hostname = hostname,
        port = port,
        username = "dev",
        credentialId = 1L,
        lastConnectedAt = null,
        createdAt = 0L,
        resilientSession = resilientSession,
        tmuxSessionName = tmuxSessionName,
    )

    @Test
    fun validateTmuxSessionNameAcceptsBlankAndSafeTokens() {
        assertNull(validateTmuxSessionName(""))
        assertNull(validateTmuxSessionName("   "))
        assertNull(validateTmuxSessionName("api"))
        assertNull(validateTmuxSessionName("api-dev_2"))
        assertNull(validateTmuxSessionName("a".repeat(MAX_TMUX_SESSION_NAME_LENGTH)))

        assertNotNull(validateTmuxSessionName("a".repeat(MAX_TMUX_SESSION_NAME_LENGTH + 1)))
        assertNotNull(validateTmuxSessionName("api:1"))
        assertNotNull(validateTmuxSessionName("api.2"))
        assertNotNull(validateTmuxSessionName("my session"))
        assertNotNull(validateTmuxSessionName("api;rm"))
    }

    @Test
    fun normalizeAndResolveMapBlankAndDefaultToNullOrDefault() {
        assertNull(normalizeTmuxSessionName(null))
        assertNull(normalizeTmuxSessionName(""))
        assertNull(normalizeTmuxSessionName("   "))
        assertNull(normalizeTmuxSessionName("shellsurge"))
        assertNull(normalizeTmuxSessionName("  shellsurge  "))
        assertEquals("api", normalizeTmuxSessionName("  api  "))

        assertEquals(DEFAULT_TMUX_SESSION_NAME, resolveTmuxSessionName(null))
        assertEquals(DEFAULT_TMUX_SESSION_NAME, resolveTmuxSessionName("shellsurge"))
        assertEquals("api-2", resolveTmuxSessionName("api-2"))
        assertNull(customTmuxSessionName("shellsurge"))
        assertEquals("ui", customTmuxSessionName("ui"))
    }

    @Test
    fun formatCompactSessionLabelDeduplicatesCaseInsensitiveToken() {
        assertEquals("devbox", formatCompactSessionLabel("devbox", null, resilientSession = true))
        assertEquals("devbox", formatCompactSessionLabel("devbox", "shellsurge", resilientSession = true))
        assertEquals("devbox", formatCompactSessionLabel("devbox", "api", resilientSession = false))
        assertEquals("devbox · api", formatCompactSessionLabel("devbox", "api", resilientSession = true))
        assertEquals("devbox - API", formatCompactSessionLabel("devbox - API", "api", resilientSession = true))
        assertEquals("devbox (api)", formatCompactSessionLabel("devbox (api)", "api", resilientSession = true))
        // Substring inside another word is not a standalone token.
        assertEquals("rapid · api", formatCompactSessionLabel("rapid", "api", resilientSession = true))
    }

    @Test
    fun matchesSavedHostSessionChecksHostResilienceAndTmuxName() {
        val defaultHost = host(1, resilientSession = true, tmuxSessionName = null)
        val apiHost = host(2, resilientSession = true, tmuxSessionName = "api")
        val plainHost = host(3, resilientSession = false, tmuxSessionName = null)

        assertTrue(matchesSavedHostSession(defaultHost, 1L, sessionResilient = true, sessionTmuxName = null))
        assertTrue(matchesSavedHostSession(defaultHost, 1L, sessionResilient = true, sessionTmuxName = "shellsurge"))
        assertFalse(matchesSavedHostSession(defaultHost, 1L, sessionResilient = true, sessionTmuxName = "api"))
        assertFalse(matchesSavedHostSession(defaultHost, 1L, sessionResilient = false, sessionTmuxName = null))

        assertTrue(matchesSavedHostSession(apiHost, 2L, sessionResilient = true, sessionTmuxName = "api"))
        assertFalse(matchesSavedHostSession(apiHost, 2L, sessionResilient = true, sessionTmuxName = "ui"))
        assertFalse(matchesSavedHostSession(apiHost, 99L, sessionResilient = true, sessionTmuxName = "api"))

        assertTrue(matchesSavedHostSession(plainHost, 3L, sessionResilient = false, sessionTmuxName = null))
        assertFalse(matchesSavedHostSession(plainHost, 3L, sessionResilient = true, sessionTmuxName = null))
    }

    @Test
    fun nextDuplicatedTmuxSessionNameAutoSuffixesAndSkipsCollisions() {
        val defaultHost = host(1, tmuxSessionName = null)
        assertEquals("shellsurge-2", nextDuplicatedTmuxSessionName(defaultHost, listOf(defaultHost)))

        val apiHost = host(2, tmuxSessionName = "api")
        val api2 = host(3, tmuxSessionName = "api-2")
        val otherHost = host(4, hostname = "other.local", tmuxSessionName = "api-3")
        val otherPort = host(5, port = 2222, tmuxSessionName = "api-3")
        assertEquals(
            "api-3",
            nextDuplicatedTmuxSessionName(apiHost, listOf(apiHost, api2, otherHost, otherPort)),
        )

        val api3SameBox = host(6, tmuxSessionName = "api-3")
        assertEquals(
            "api-4",
            nextDuplicatedTmuxSessionName(api2, listOf(apiHost, api2, api3SameBox)),
        )

        val plainHost = host(7, resilientSession = false, tmuxSessionName = "notes")
        assertEquals("notes", nextDuplicatedTmuxSessionName(plainHost, listOf(plainHost)))
    }
}
