package io.github.lordofpolls.shellwave.core.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T049: OpenAI-compatible backend — HTTPS enforcement, auth headers, response parsing. */
class OpenAiCompatibleTextBackendTest {

    private data class Captured(val url: String, val headers: Map<String, String>, val body: String)

    private class FakeExchange(var response: HttpExchangeResponse) : HttpExchange {
        var captured: Captured? = null
        override fun execute(url: String, headers: Map<String, String>, body: String): HttpExchangeResponse {
            captured = Captured(url, headers, body)
            return response
        }
    }

    private fun request() = TextGenerationRequest(
        systemPrompt = "Be brief.",
        userPrompt = "Say hi",
        maxTokens = 64,
        temperature = 0.2f,
    )

    private fun backend(
        config: AiProviderConfig,
        key: String? = "sk-test",
        exchange: FakeExchange,
    ) = OpenAiCompatibleTextBackend(
        configProvider = { config },
        apiKeyProvider = { key },
        exchange = exchange,
    )

    private fun okBody(content: String) =
        """{"choices":[{"message":{"role":"assistant","content":"$content"}}]}"""

    @Test
    fun disabledConfigNeverCallsNetwork() = runBlocking {
        val exchange = FakeExchange(HttpExchangeResponse(200, okBody("hi")))
        val result = backend(AiProviderConfig(), exchange = exchange).generateText(request())
        assertNull(result.text)
        assertTrue(result.unavailableNotice!!.contains("not enabled"))
        assertNull(exchange.captured)
    }

    @Test
    fun openRouterSendsAuthAndTitleAndParsesContent() = runBlocking {
        val exchange = FakeExchange(HttpExchangeResponse(200, okBody("hello there")))
        val config = AiProviderConfig(
            providerType = AiProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            modelId = "google/gemini-2.5-flash-lite",
            promptRefinementEnabled = true,
        )
        val result = backend(config, exchange = exchange).generateText(request())
        assertEquals("hello there", result.text)
        assertEquals("google/gemini-2.5-flash-lite", result.modelLabel)

        val captured = exchange.captured!!
        assertEquals("https://openrouter.ai/api/v1/chat/completions", captured.url)
        assertEquals("Bearer sk-test", captured.headers["Authorization"])
        assertEquals("ShellSurge", captured.headers["X-Title"])
        assertTrue(captured.body.contains("\"model\":\"google/gemini-2.5-flash-lite\""))
        assertTrue(captured.body.contains("\"max_tokens\":64"))
        assertTrue(captured.body.contains("\"role\":\"system\""))
    }

    @Test
    fun plainHttpToRemoteRejectedButLoopbackAllowed() = runBlocking {
        val exchange = FakeExchange(HttpExchangeResponse(200, okBody("local hi")))
        val remote = AiProviderConfig(
            providerType = AiProviderType.CUSTOM_OPENAI_COMPATIBLE,
            baseUrl = "http://api.example.com/v1",
            modelId = "m",
        )
        val rejected = backend(remote, key = null, exchange = exchange).generateText(request())
        assertNull(rejected.text)
        assertTrue(rejected.unavailableNotice!!.contains("HTTPS"))
        assertNull(exchange.captured)

        val loopback = remote.copy(baseUrl = "http://127.0.0.1:11434/v1")
        val allowed = backend(loopback, key = null, exchange = exchange).generateText(request())
        assertEquals("local hi", allowed.text)
        assertEquals("http://127.0.0.1:11434/v1/chat/completions", exchange.captured!!.url)
        assertFalse(exchange.captured!!.headers.containsKey("Authorization"))
    }

    @Test
    fun remoteDigestRequiresExplicitConfirmation() {
        val unconfirmed = AiProviderConfig(
            providerType = AiProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            modelId = "m",
            autoSessionDigestEnabled = true,
            remoteDigestConfirmed = false,
        )
        assertTrue(unconfirmed.validationError()!!.contains("confirmation"))
        assertNull(unconfirmed.copy(remoteDigestConfirmed = true).validationError())
        // Loopback digests need no confirmation.
        val local = unconfirmed.copy(baseUrl = "http://localhost:11434/v1")
        assertNull(local.validationError())
    }

    @Test
    fun missingOpenRouterKeyAndHttpErrorsSurfaceAsNotices() = runBlocking {
        val exchange = FakeExchange(HttpExchangeResponse(500, "server exploded"))
        val config = AiProviderConfig(
            providerType = AiProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            modelId = "m",
        )
        val noKey = backend(config, key = null, exchange = exchange).generateText(request())
        assertTrue(noKey.unavailableNotice!!.contains("API key"))

        val http500 = backend(config, exchange = exchange).generateText(request())
        assertNull(http500.text)
        assertTrue(http500.unavailableNotice!!.contains("500"))
        assertTrue(http500.unavailableNotice.contains("server exploded"))
    }

    @Test
    fun urlNormalization() {
        assertEquals(
            "https://x/v1/chat/completions",
            OpenAiCompatibleTextBackend.normalizeChatCompletionsUrl("https://x/v1/"),
        )
        assertEquals(
            "https://x/v1/chat/completions",
            OpenAiCompatibleTextBackend.normalizeChatCompletionsUrl("https://x/v1/chat/completions"),
        )
    }

    @Test
    fun freeOpenRouterExpandsBudgetAndRetriesWhenReasoningExhaustsLength() = runBlocking {
        val bodies = mutableListOf<String>()
        var call = 0
        val backend = OpenAiCompatibleTextBackend(
            configProvider = {
                AiProviderConfig(
                    providerType = AiProviderType.OPENROUTER,
                    baseUrl = OPENROUTER_BASE_URL,
                    modelId = OPENROUTER_DEFAULT_MODEL,
                    promptRefinementEnabled = true,
                )
            },
            apiKeyProvider = { "sk-or-test" },
            exchange = HttpExchange { _, _, body ->
                bodies += body
                call++
                if (call == 1) {
                    HttpExchangeResponse(
                        200,
                        """{"model":"nvidia/nemotron:free","choices":[{"finish_reason":"length","message":{"role":"assistant","content":"","reasoning":"thinking hard"}}]}""",
                    )
                } else {
                    HttpExchangeResponse(
                        200,
                        """{"model":"nvidia/nemotron:free","choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"Polished prompt"}}]}""",
                    )
                }
            },
        )

        val result = backend.generateText(request())
        assertEquals("Polished prompt", result.text)
        assertEquals("nvidia/nemotron:free", result.modelLabel)
        assertEquals(2, bodies.size)
        assertTrue("first attempt must expand max_tokens >= 1024: ${bodies[0]}", bodies[0].contains("\"max_tokens\":1024"))
        assertTrue("first attempt must include reasoning object: ${bodies[0]}", bodies[0].contains("\"reasoning\""))
        assertTrue("retry must expand max_tokens >= 2048: ${bodies[1]}", bodies[1].contains("\"max_tokens\":4096"))
    }

    @Test
    fun parsesArrayContentStripsThinkBlocksAndSurfacesEmbeddedErrors() {
        val arrayResp = OpenAiCompatibleTextBackend.parseCompletionResponse(
            """{"model":"m1","choices":[{"finish_reason":"stop","message":{"content":[{"type":"text","text":"<think>draft</think>polished "},{"type":"text","text":"result"}]}}]}""",
        )
        assertEquals("polished result", arrayResp.content)
        assertEquals("m1", arrayResp.responseModel)
        assertNull(arrayResp.errorMessage)

        val embeddedErr = OpenAiCompatibleTextBackend.parseCompletionResponse(
            """{"error":{"message":"Provider returned error","metadata":{"raw":"rate limit exceeded"}}}""",
        )
        assertNull(embeddedErr.content)
        assertTrue(embeddedErr.errorMessage!!.contains("Provider returned error"))
        assertTrue(embeddedErr.errorMessage.contains("rate limit exceeded"))
    }
}
