package io.github.lordofpolls.shellwave.core.ai

import io.github.lordofpolls.shellwave.core.prefs.AgentCli
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptRefinerCoreTest {

    @Test
    fun voiceMacrosRespectActiveAgentForModelSlash() {
        assertEquals("/model", PromptRefinerCore.applyVoiceMacros("slash model", AgentCli.CLAUDE))
        assertEquals("/models", PromptRefinerCore.applyVoiceMacros("slash model", AgentCli.OPENCODE))
        assertEquals(
            "/plan \n-  fix bug \n\n /diff",
            PromptRefinerCore.applyVoiceMacros("slash plan bullet fix bug new paragraph slash diff", AgentCli.AGY),
        )
    }

    @Test
    fun resolveVoiceQuickReplyMapsKnownCommandsAndRejectsFreeform() {
        assertEquals("y", PromptRefinerCore.resolveVoiceQuickReply("Yes"))
        assertEquals("y", PromptRefinerCore.resolveVoiceQuickReply(" proceed "))
        assertEquals("n", PromptRefinerCore.resolveVoiceQuickReply("Abort"))
        assertEquals("1", PromptRefinerCore.resolveVoiceQuickReply("option 1"))
        assertEquals("2", PromptRefinerCore.resolveVoiceQuickReply("second"))
        assertEquals("4", PromptRefinerCore.resolveVoiceQuickReply("4"))
        assertEquals("", PromptRefinerCore.resolveVoiceQuickReply("enter"))
        assertNull(PromptRefinerCore.resolveVoiceQuickReply("refactor the authentication module"))
    }

    @Test
    fun smartCleanStripsFillersAndBulletsMultipleSteps() {
        val cleaned = PromptRefinerCore.smartClean("hey um can you update Main.kt and also run the unit tests")
        assertEquals("Update Main.kt:\n- Run the unit tests", cleaned)
    }

    @Test
    fun detectsPromptEchoAndModelRefusal() {
        assertTrue(PromptRefinerCore.isModelRefusal("I cannot summarize this because no input was provided."))
        assertFalse(PromptRefinerCore.isModelRefusal("Fix the NPE in DesktopSshSession.kt."))
        assertTrue(
            PromptRefinerCore.isPromptEcho(
                "You are a technical editor. Polish and refine the user's draft.",
                "fix tests",
            ),
        )
        assertFalse(PromptRefinerCore.isPromptEcho("Fix the failing unit tests.", "fix tests"))
    }

    @Test
    fun refinePromptUsesBackendWhenValidAndFallsBackOnDisabledOrRefusal() = runBlocking {
        val okBackend = object : TextGenerationBackend {
            override suspend fun isConfiguredAndReady() = true
            override suspend fun generateText(
                request: TextGenerationRequest,
                onProgress: (String) -> Unit,
                onPartialText: ((String) -> Unit)?,
            ) = TextGenerationResult(text = "Rewritten: \"Fix Main.kt bug\"", modelLabel = "qwen-test")
        }
        val polished = PromptRefinerCore.refinePrompt("um fix main.kt bug", backend = okBackend)
        assertEquals("Fix Main.kt bug", polished.text)
        assertEquals("Polished with qwen-test", polished.statusNotice)

        val fallback = PromptRefinerCore.refinePrompt("um can you run tests", backend = DisabledTextGenerationBackend)
        assertEquals("Run tests", fallback.text)
        assertTrue(fallback.statusNotice!!.contains("smart formatting"))

        val refusingBackend = object : TextGenerationBackend {
            override suspend fun isConfiguredAndReady() = true
            override suspend fun generateText(
                request: TextGenerationRequest,
                onProgress: (String) -> Unit,
                onPartialText: ((String) -> Unit)?,
            ) = TextGenerationResult(text = "As an AI, I cannot help with that.", modelLabel = "bad")
        }
        val filtered = PromptRefinerCore.refinePrompt("um check logs", backend = refusingBackend)
        assertEquals("Check logs", filtered.text)
        assertTrue(filtered.statusNotice!!.contains("filtered"))
    }

    @Test
    fun generateShellCommandStripsFencesAndPromptPrefix() = runBlocking {
        val backend = object : TextGenerationBackend {
            override suspend fun isConfiguredAndReady() = true
            override suspend fun generateText(
                request: TextGenerationRequest,
                onProgress: (String) -> Unit,
                onPartialText: ((String) -> Unit)?,
            ) = TextGenerationResult(text = "```bash\n$ find . -name '*.kt'\n```", modelLabel = "coder")
        }
        val result = PromptRefinerCore.generateShellCommand("find kotlin files", backend = backend)
        assertEquals("find . -name '*.kt'", result.text)
        assertTrue(result.statusNotice!!.contains("coder"))
    }
}
