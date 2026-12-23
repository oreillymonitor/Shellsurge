package io.github.lordofpolls.shellwave.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStartupBootstrapTest {

    @Test
    fun quoteStartupDirectoryExpandsTildeAndQuotesPaths() {
        assertNull(quoteStartupDirectory("   \r\n "))
        assertEquals("\"\$HOME\"", quoteStartupDirectory("~"))
        assertEquals("\"\$HOME\"/'my projects'", quoteStartupDirectory("~/my projects"))
        assertEquals("'/opt/app dir'", quoteStartupDirectory("/opt/app dir"))
    }

    @Test
    fun buildStartupBootstrapCoversResilientAndPlainCombinations() {
        assertNull(buildStartupBootstrap(resilientSession = false, startupDirectory = null, autoLaunchCommand = null))
        assertEquals(
            RESILIENT_SESSION_BOOTSTRAP,
            buildStartupBootstrap(resilientSession = true, startupDirectory = null, autoLaunchCommand = null),
        )
        assertEquals(
            "cd \"\$HOME\"/'work' && claude -c",
            buildStartupBootstrap(
                resilientSession = false,
                startupDirectory = "~/work",
                autoLaunchCommand = "claude -c",
            ),
        )

        val resilientFull = buildStartupBootstrap(
            resilientSession = true,
            startupDirectory = "~/work",
            autoLaunchCommand = "claude -c",
        )!!
        assertTrue(resilientFull.contains("tmux has-session -t shellsurge"))
        assertTrue(resilientFull.contains("exec tmux attach -t shellsurge"))
        assertTrue(resilientFull.contains("cd \"\$HOME\"/'work' &&"))
        assertTrue(resilientFull.contains("tmux send-keys -t shellsurge -l 'claude -c'"))
        assertTrue(resilientFull.contains("tmux not found on this host"))
    }
}
