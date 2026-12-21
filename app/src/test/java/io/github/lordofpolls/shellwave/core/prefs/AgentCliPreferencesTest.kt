package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.AndroidKeyValueStore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCliPreferencesTest {

    private val prefs = FakeSharedPreferences()
    private val store = AndroidKeyValueStore(prefs)

    @Test
    fun `defaults to Claude Code and OpenCode when unset`() {
        assertEquals(listOf(AgentCli.CLAUDE, AgentCli.OPENCODE), AgentCliPreferences.getEnabledAgents(store))
        assertTrue(AgentCliPreferences.isAgentEnabled(store, AgentCli.CLAUDE))
        assertTrue(AgentCliPreferences.isAgentEnabled(store, AgentCli.OPENCODE))
        assertFalse(AgentCliPreferences.isAgentEnabled(store, AgentCli.AGY))
        assertEquals(AgentCli.CLAUDE, AgentCliPreferences.getSelectedAgent(store))
    }

    @Test
    fun `enabling and disabling agents preserves enum order and updates fallback selection`() {
        AgentCliPreferences.setAgentEnabled(store, AgentCli.AIDER, true)
        AgentCliPreferences.setAgentEnabled(store, AgentCli.AGY, true)
        assertEquals(
            listOf(AgentCli.CLAUDE, AgentCli.OPENCODE, AgentCli.AIDER, AgentCli.AGY),
            AgentCliPreferences.getEnabledAgents(store),
        )

        AgentCliPreferences.setSelectedAgent(store, AgentCli.CLAUDE)
        assertEquals(AgentCli.CLAUDE, AgentCliPreferences.getSelectedAgent(store))

        // Disabling the currently selected agent falls back to the first remaining enabled agent.
        AgentCliPreferences.setAgentEnabled(store, AgentCli.CLAUDE, false)
        assertEquals(AgentCli.OPENCODE, AgentCliPreferences.getSelectedAgent(store))
    }

    @Test
    fun `disabling every agent persists empty list instead of reverting to defaults`() {
        AgentCliPreferences.DEFAULT_ENABLED.forEach { agent ->
            AgentCliPreferences.setAgentEnabled(store, agent, false)
        }
        assertEquals(emptyList<AgentCli>(), AgentCliPreferences.getEnabledAgents(store))
        assertNull(AgentCliPreferences.getSelectedAgent(store))
    }
}
