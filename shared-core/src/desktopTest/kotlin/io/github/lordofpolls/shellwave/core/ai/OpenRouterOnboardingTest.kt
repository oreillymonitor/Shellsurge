package io.github.lordofpolls.shellwave.core.ai

import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import io.github.lordofpolls.shellwave.core.crypto.VaultCapabilities
import io.github.lordofpolls.shellwave.core.crypto.VaultLockState
import io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

class OpenRouterOnboardingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun pkcePairAndAuthUrlUseS256AndEncodedCallback() {
        val pair = OpenRouterOAuthFlow.generatePkcePair()
        assertTrue(pair.verifier.length >= 43)
        assertFalse(pair.verifier.contains('='))
        assertFalse(pair.challenge.contains('='))

        val expectedChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256")
                .digest(pair.verifier.toByteArray(StandardCharsets.US_ASCII)),
        )
        assertEquals(expectedChallenge, pair.challenge)

        val callback = "http://127.0.0.1:41234/callback/abc-123"
        val authUrl = OpenRouterOAuthFlow.buildAuthUrl(callback, pair.challenge)
        assertTrue(authUrl.startsWith("$OPENROUTER_AUTH_URL?"))
        assertTrue(authUrl.contains("code_challenge_method=S256"))
        val rawQuery = URI.create(authUrl).rawQuery
        assertEquals(callback, OpenRouterOAuthFlow.extractQueryParam(rawQuery, "callback_url"))
        assertEquals(pair.challenge, OpenRouterOAuthFlow.extractQueryParam(rawQuery, "code_challenge"))
    }

    @Test
    fun authenticateHandlesWrongPathCallbackCspAndExchangesCodeForKey() = runBlocking {
        var capturedExchangeUrl: String? = null
        var capturedExchangeBody: String? = null
        var capturedChallenge: String? = null
        var wrongPathStatus = -1
        var callbackStatus = -1
        var callbackCsp: String? = null
        var callbackHtml = ""

        val result = OpenRouterOAuthFlow.authenticate(
            openBrowser = { authUrl ->
                val rawQuery = URI.create(authUrl).rawQuery
                val callbackUrl = OpenRouterOAuthFlow.extractQueryParam(rawQuery, "callback_url")!!
                capturedChallenge = OpenRouterOAuthFlow.extractQueryParam(rawQuery, "code_challenge")
                val baseUri = URI.create(callbackUrl)

                val client = HttpClient.newHttpClient()
                wrongPathStatus = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:${baseUri.port}/wrong")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(),
                ).statusCode()

                val okResp = client.send(
                    HttpRequest.newBuilder(URI.create("$callbackUrl?code=auth_code_xyz")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
                callbackStatus = okResp.statusCode()
                callbackCsp = okResp.headers().firstValue("Content-Security-Policy").orElse(null)
                callbackHtml = okResp.body()
                true
            },
            exchange = HttpExchange { url, _, body ->
                capturedExchangeUrl = url
                capturedExchangeBody = body
                HttpExchangeResponse(200, """{"key":"sk-or-v1-provisioned"}""")
            },
            timeoutMs = 10_000L,
        )

        assertEquals(404, wrongPathStatus)
        assertEquals(200, callbackStatus)
        assertEquals("default-src 'none'", callbackCsp)
        assertTrue(callbackHtml.contains("Connected to OpenRouter"))
        assertEquals(OPENROUTER_KEYS_EXCHANGE_URL, capturedExchangeUrl)

        val payload = Json.parseToJsonElement(capturedExchangeBody!!).jsonObject
        assertEquals("auth_code_xyz", payload["code"]?.jsonPrimitive?.content)
        assertEquals("S256", payload["code_challenge_method"]?.jsonPrimitive?.content)
        val verifier = payload["code_verifier"]?.jsonPrimitive?.content!!
        val recomputed = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256")
                .digest(verifier.toByteArray(StandardCharsets.US_ASCII)),
        )
        assertEquals(capturedChallenge, recomputed)
        assertEquals("sk-or-v1-provisioned", result.getOrNull())
    }

    @Test
    fun connectionTesterTranslatesStatusesAndFailsClosed() = runBlocking {
        val openRouter = AiProviderConfig(
            providerType = AiProviderType.OPENROUTER,
            baseUrl = OPENROUTER_BASE_URL,
            modelId = OPENROUTER_DEFAULT_MODEL,
            promptRefinementEnabled = true,
        )

        // Missing key fails before calling exchange.
        var called = false
        val missingKey = AiConnectionTester.testConnection(openRouter, apiKey = null) { _, _, _ ->
            called = true
            HttpExchangeResponse(200, "{}")
        }
        assertFalse(missingKey.ok)
        assertFalse(called)

        // Non-HTTPS remote endpoint fails closed before calling exchange.
        val insecure = openRouter.copy(baseUrl = "http://openrouter.ai/api/v1")
        val insecureRes = AiConnectionTester.testConnection(insecure, apiKey = "sk-test") { _, _, _ ->
            called = true
            HttpExchangeResponse(200, "{}")
        }
        assertFalse(insecureRes.ok)
        assertFalse(called)
        assertTrue(insecureRes.message.contains("HTTPS"))

        val ok = AiConnectionTester.testConnection(openRouter, apiKey = "sk-test") { _, _, _ ->
            HttpExchangeResponse(200, """{"choices":[{"message":{"content":"OK"}}]}""")
        }
        assertTrue(ok.ok)
        assertTrue(ok.message.contains("openrouter/free"))

        val routedOk = AiConnectionTester.testConnection(openRouter, apiKey = "sk-test") { _, _, _ ->
            HttpExchangeResponse(200, """{"model":"qwen/qwen3:free","choices":[{"message":{"content":"OK"}}]}""")
        }
        assertTrue(routedOk.ok)
        assertTrue("expected routed model in '${routedOk.message}'", routedOk.message.contains("via qwen/qwen3:free"))

        val http200Err = AiConnectionTester.testConnection(openRouter, apiKey = "sk-test") { _, _, _ ->
            HttpExchangeResponse(200, """{"error":{"message":"Provider returned error","metadata":{"raw":"overloaded"}}}""")
        }
        assertFalse(http200Err.ok)
        assertTrue("expected embedded error in '${http200Err.message}'", http200Err.message.contains("overloaded"))

        val r401 = AiConnectionTester.testConnection(openRouter, apiKey = "bad") { _, _, _ ->
            HttpExchangeResponse(401, """{"error":{"message":"Unauthorized"}}""")
        }
        assertFalse(r401.ok)
        assertTrue(r401.message.contains("401"))

        val r402 = AiConnectionTester.testConnection(openRouter, apiKey = "sk") { _, _, _ ->
            HttpExchangeResponse(402, """{"error":{"message":"Insufficient credits"}}""")
        }
        assertFalse(r402.ok)
        assertTrue(r402.message.contains("Free auto-router"))

        val r404 = AiConnectionTester.testConnection(openRouter, apiKey = "sk") { _, _, _ ->
            HttpExchangeResponse(404, """{"error":{"message":"No endpoints found"}}""")
        }
        assertFalse(r404.ok)
        assertTrue(r404.message.contains("openrouter/free"))

        val r429 = AiConnectionTester.testConnection(openRouter, apiKey = "sk") { _, _, _ ->
            HttpExchangeResponse(429, "{}")
        }
        assertFalse(r429.ok)
        assertTrue(r429.message.contains("20 req/min"))

        val local = AiProviderConfig(
            providerType = AiProviderType.CUSTOM_OPENAI_COMPATIBLE,
            baseUrl = "http://127.0.0.1:11434/v1",
            modelId = "qwen2.5-coder:7b",
        )
        val localDown = AiConnectionTester.testConnection(local, apiKey = null) { _, _, _ ->
            throw IOException("Connection refused")
        }
        assertFalse(localDown.ok)
        assertTrue(localDown.message.contains("Ollama"))
    }

    @Test
    fun apiKeyStoreExistsAndClear() = runBlocking {
        val fakeKey = object : MasterKeyProvider {
            override val capabilities: StateFlow<VaultCapabilities> = MutableStateFlow(
                VaultCapabilities(VaultUnlockMode.PORTAL_AUTO_UNLOCK, VaultLockState.UNLOCKED),
            )
            override suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit> = Result.success(Unit)
            override suspend fun seal(alias: String, plaintext: ByteArray): SealedBox =
                SealedBox(ByteArray(12) { 1 }, plaintext.copyOf())
            override suspend fun unseal(alias: String, box: SealedBox): ByteArray = box.ciphertext.copyOf()
            override fun lock() = Unit
            override fun recordUserActivity() = Unit
        }
        val file = tmp.newFile("ai_api_key.sealed").apply { delete() }
        val store = AiApiKeyStore(fakeKey, file)

        assertFalse(store.exists())
        assertNull(store.load())

        store.save("sk-or-v1-secret")
        assertTrue(store.exists())
        assertEquals("sk-or-v1-secret", store.load())

        store.clear()
        assertFalse(store.exists())
        assertNotNull(store)
        assertNull(store.load())
    }
}
