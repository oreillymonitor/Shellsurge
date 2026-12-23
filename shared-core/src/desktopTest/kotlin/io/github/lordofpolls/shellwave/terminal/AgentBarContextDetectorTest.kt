package io.github.lordofpolls.shellwave.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentBarContextDetectorTest {

    @Test
    fun detectsNumberedApprovalMenu() {
        val tail = """
            Allow bash command `git status`?
            ❯ 1. Yes
              2. Yes, and don't ask again
              3. No
            Esc to cancel · Enter to select
        """.trimIndent()

        val ctx = detectAgentBarContext(tail)
        assertTrue("expected NumberedChoices, got $ctx", ctx is AgentBarContext.NumberedChoices)
        val choices = (ctx as AgentBarContext.NumberedChoices).choices
        assertEquals(3, choices.size)
        assertEquals("1", choices[0].sendText)
        assertEquals("2", choices[1].sendText)
        assertEquals("3", choices[2].sendText)
        assertTrue(choices[0].label.startsWith("1:"))
    }

    @Test
    fun rejectsPlainProseNumberedListWithoutCueOrCursor() {
        val tail = """
            Summary of changes:
            1. First change — updated the parser to handle edge cases.
            2. Second change — cleaned up the formatting helpers.
            Everything is now green.
        """.trimIndent()

        assertEquals(AgentBarContext.Default, detectAgentBarContext(tail))
    }

    @Test
    fun detectsYesNoDefaultVariants() {
        assertEquals(
            AgentBarContext.YesNoPrompt(defaultYes = true),
            detectAgentBarContext("Continue with installation? [Y/n]"),
        )
        assertEquals(
            AgentBarContext.YesNoPrompt(defaultYes = false),
            detectAgentBarContext("Delete temp files? (y/N)"),
        )
        assertEquals(
            AgentBarContext.YesNoPrompt(defaultYes = null),
            detectAgentBarContext("Proceed? [y/n]"),
        )
    }

    @Test
    fun detectsPasswordAndPassphrasePrompts() {
        assertEquals(
            AgentBarContext.PasswordPrompt,
            detectAgentBarContext("user@host's password:"),
        )
        assertEquals(
            AgentBarContext.PasswordPrompt,
            detectAgentBarContext("Enter passphrase for key '/home/alice/.ssh/id_ed25519':"),
        )
    }

    @Test
    fun detectsRunningStateFromSpinnerOrMarkers() {
        assertEquals(AgentBarContext.Running, detectAgentBarContext("⠋\n"))
        assertEquals(AgentBarContext.Running, detectAgentBarContext("Thinking... (esc to interrupt)"))
        assertEquals(AgentBarContext.Running, detectAgentBarContext("Working… ctrl+c to interrupt"))
    }

    @Test
    fun blankOrOrdinaryShellReturnsDefault() {
        assertEquals(AgentBarContext.Default, detectAgentBarContext(""))
        assertEquals(AgentBarContext.Default, detectAgentBarContext("alice@fedora:~$ ls -la\ntotal 0"))
    }
}
