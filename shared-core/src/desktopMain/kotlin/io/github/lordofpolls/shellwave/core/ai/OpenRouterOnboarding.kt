package io.github.lordofpolls.shellwave.core.ai

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
const val OPENROUTER_DEFAULT_MODEL = "openrouter/free"
const val OPENROUTER_AUTH_URL = "https://openrouter.ai/auth"
const val OPENROUTER_KEYS_EXCHANGE_URL = "https://openrouter.ai/api/v1/auth/keys"
const val OPENROUTER_KEYS_PAGE_URL = "https://openrouter.ai/settings/keys"
const val OPENROUTER_MODELS_PAGE_URL = "https://openrouter.ai/models"

data class AiModelPreset(val id: String, val label: String, val hint: String)

val OPENROUTER_MODEL_PRESETS: List<AiModelPreset> = listOf(
    AiModelPreset(
        id = "openrouter/free",
        label = "Free auto-router",
        hint = "Zero-cost router across available free models (50 req/day without credits).",
    ),
    AiModelPreset(
        id = "google/gemini-2.5-flash",
        label = "Gemini 2.5 Flash",
        hint = "Fast and inexpensive; great for prompt polish and CLI commands.",
    ),
    AiModelPreset(
        id = "anthropic/claude-haiku-4.5",
        label = "Claude Haiku 4.5",
        hint = "Crisp coding and shell instructions.",
    ),
    AiModelPreset(
        id = "openai/gpt-4o-mini",
        label = "GPT-4o Mini",
        hint = "Reliable low-cost general model.",
    ),
)

data class LocalAiPreset(val label: String, val baseUrl: String, val defaultModel: String)

val LOCAL_AI_PRESETS: List<LocalAiPreset> = listOf(
    LocalAiPreset("Ollama", "http://127.0.0.1:11434/v1", "qwen2.5-coder:7b"),
    LocalAiPreset("LM Studio", "http://127.0.0.1:1234/v1", "local-model"),
    LocalAiPreset("llama-server", "http://127.0.0.1:8080/v1", "local"),
)

/**
 * OpenRouter OAuth PKCE flow for desktop: spins up a short-lived loopback callback server on an
 * ephemeral port with a random path nonce, opens the user's browser to OpenRouter's consent screen,
 * and exchanges the returned authorization code for a user-controlled API key.
 */
object OpenRouterOAuthFlow {
    data class PkcePair(val verifier: String, val challenge: String)

    fun generatePkcePair(random: SecureRandom = SecureRandom()): PkcePair {
        val verifierBytes = ByteArray(32)
        random.nextBytes(verifierBytes)
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val verifier = encoder.encodeToString(verifierBytes)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        val challenge = encoder.encodeToString(digest)
        return PkcePair(verifier = verifier, challenge = challenge)
    }

    fun buildAuthUrl(callbackUrl: String, codeChallenge: String): String {
        val enc = StandardCharsets.UTF_8
        return "$OPENROUTER_AUTH_URL" +
            "?callback_url=${URLEncoder.encode(callbackUrl, enc)}" +
            "&code_challenge=${URLEncoder.encode(codeChallenge, enc)}" +
            "&code_challenge_method=S256"
    }

    internal fun extractQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrEmpty()) return null
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            val rawName = if (eq >= 0) pair.substring(0, eq) else pair
            val name = URLDecoder.decode(rawName, StandardCharsets.UTF_8)
            if (name == key) {
                val rawValue = if (eq >= 0) pair.substring(eq + 1) else ""
                return URLDecoder.decode(rawValue, StandardCharsets.UTF_8)
            }
        }
        return null
    }

    suspend fun authenticate(
        openBrowser: suspend (String) -> Boolean,
        exchange: HttpExchange = JdkHttpExchange(),
        timeoutMs: Long = 180_000L,
    ): Result<String> {
        val pkce = generatePkcePair()
        val nonceBytes = ByteArray(16)
        SecureRandom().nextBytes(nonceBytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
        val callbackPath = "/callback/$nonce"
        val deferred = CompletableDeferred<Result<String>>()

        val server = withContext(Dispatchers.IO) {
            HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        }
        server.createContext("/") { httpExchange ->
            try {
                if (httpExchange.requestURI.path != callbackPath) {
                    val body = "Not found".toByteArray(StandardCharsets.UTF_8)
                    httpExchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                    httpExchange.sendResponseHeaders(404, body.size.toLong())
                    httpExchange.responseBody.use { it.write(body) }
                    return@createContext
                }
                val query = httpExchange.requestURI.rawQuery
                val code = extractQueryParam(query, "code")?.takeIf { it.isNotBlank() }
                val error = extractQueryParam(query, "error")?.takeIf { it.isNotBlank() }
                val (statusText, detailText, outcome) = when {
                    code != null -> Triple(
                        "Connected to OpenRouter",
                        "You can close this tab and return to ShellSurge.",
                        Result.success(code),
                    )
                    error != null -> Triple(
                        "OpenRouter sign-in cancelled",
                        "You can close this tab and return to ShellSurge.",
                        Result.failure<String>(IllegalStateException("OpenRouter sign-in failed: $error")),
                    )
                    else -> Triple(
                        "Missing authorization code",
                        "No authorization code was returned. You can close this tab and try again in ShellSurge.",
                        Result.failure<String>(IllegalStateException("OpenRouter did not return an authorization code.")),
                    )
                }
                val html = """
                    <!doctype html>
                    <html><head><meta charset="utf-8"><title>$statusText</title></head>
                    <body style="font-family:system-ui,sans-serif;max-width:480px;margin:4rem auto;padding:0 1.5rem">
                    <h2>$statusText</h2><p>$detailText</p>
                    </body></html>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                httpExchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                httpExchange.responseHeaders.add("Content-Security-Policy", "default-src 'none'")
                httpExchange.responseHeaders.add("Cache-Control", "no-store")
                httpExchange.sendResponseHeaders(200, html.size.toLong())
                httpExchange.responseBody.use { it.write(html) }
                deferred.complete(outcome)
            } finally {
                httpExchange.close()
            }
        }

        val callbackCode = try {
            server.start()
            val callbackUrl = "http://127.0.0.1:${server.address.port}$callbackPath"
            val authUrl = buildAuthUrl(callbackUrl, pkce.challenge)
            val opened = openBrowser(authUrl)
            if (!opened) {
                return Result.failure(
                    IllegalStateException("Could not open browser. Use 'Get a free key' and paste it below."),
                )
            }
            val waited = withTimeoutOrNull(timeoutMs) { deferred.await() }
                ?: return Result.failure(IllegalStateException("Timed out waiting for OpenRouter sign-in."))
            waited.getOrElse { return Result.failure(it) }
        } finally {
            server.stop(0)
        }

        return withContext(Dispatchers.IO) {
            exchangeCodeForKey(callbackCode, pkce.verifier, exchange)
        }
    }

    internal fun exchangeCodeForKey(
        code: String,
        codeVerifier: String,
        exchange: HttpExchange,
    ): Result<String> {
        val body = buildJsonObject {
            put("code", code)
            put("code_verifier", codeVerifier)
            put("code_challenge_method", "S256")
        }.toString()
        val response = runCatching {
            exchange.execute(
                url = OPENROUTER_KEYS_EXCHANGE_URL,
                headers = mapOf("Content-Type" to "application/json"),
                body = body,
            )
        }.getOrElse { err ->
            return Result.failure(
                IllegalStateException("Could not contact OpenRouter: ${err.message ?: err.javaClass.simpleName}"),
            )
        }
        if (response.status !in 200..299) {
            val detail = extractErrorMessage(response.body) ?: response.body.take(200)
            return Result.failure(
                IllegalStateException("OpenRouter key exchange failed (HTTP ${response.status}): $detail"),
            )
        }
        val key = runCatching {
            Json.parseToJsonElement(response.body).jsonObject["key"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return if (key != null) {
            Result.success(key)
        } else {
            Result.failure(IllegalStateException("OpenRouter response did not include an API key."))
        }
    }
}

data class AiTestResult(val ok: Boolean, val message: String, val latencyMs: Long = 0L)

/** Sends a minimal chat completion request to verify AI endpoint, model ID, and credentials. */
object AiConnectionTester {
    suspend fun testConnection(
        config: AiProviderConfig,
        apiKey: String?,
        exchange: HttpExchange = JdkHttpExchange(),
    ): AiTestResult {
        if (config.providerType == AiProviderType.DISABLED) {
            return AiTestResult(ok = false, message = "AI assistance is disabled.")
        }
        config.validationError()?.let { problem ->
            return AiTestResult(ok = false, message = problem)
        }
        if (config.providerType == AiProviderType.OPENROUTER && apiKey.isNullOrBlank()) {
            return AiTestResult(ok = false, message = "Enter or sign in for an OpenRouter API key first.")
        }

        val url = OpenAiCompatibleTextBackend.normalizeChatCompletionsUrl(config.baseUrl)
        val headers = buildMap {
            put("Content-Type", "application/json")
            if (!apiKey.isNullOrBlank()) put("Authorization", "Bearer $apiKey")
            if (config.providerType == AiProviderType.OPENROUTER) put("X-Title", "ShellSurge")
        }
        val isFreeOpenRouter = config.providerType == AiProviderType.OPENROUTER &&
            (config.modelId == OPENROUTER_DEFAULT_MODEL || config.modelId.endsWith(":free"))
        val body = OpenAiCompatibleTextBackend.buildRequestBody(
            config = config,
            request = TextGenerationRequest(
                systemPrompt = "Reply briefly.",
                userPrompt = "Reply with OK.",
                maxTokens = if (isFreeOpenRouter) 256 else 32,
            ),
            maxTokens = if (isFreeOpenRouter) 256 else 32,
            reasoningEffort = if (isFreeOpenRouter) "low" else null,
            excludeReasoning = isFreeOpenRouter,
        )

        return withContext(Dispatchers.IO) {
            val startedNs = System.nanoTime()
            val response = runCatching { exchange.execute(url, headers, body) }.getOrElse { err ->
                val hint = if (config.isLoopbackBaseUrl) {
                    " Is your local server (Ollama / LM Studio / llama-server) running at ${config.baseUrl}?"
                } else {
                    ""
                }
                return@withContext AiTestResult(
                    ok = false,
                    message = "Could not reach ${config.baseUrl}: ${err.message ?: err.javaClass.simpleName}.$hint",
                )
            }
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
            when (response.status) {
                in 200..299 -> {
                    val parsed = OpenAiCompatibleTextBackend.parseCompletionResponse(response.body)
                    if (parsed.errorMessage != null) {
                        AiTestResult(
                            ok = false,
                            message = "Endpoint error: ${parsed.errorMessage}",
                            latencyMs = elapsedMs,
                        )
                    } else {
                        val routed = parsed.responseModel?.takeIf { it != config.modelId }
                        val targetLabel = if (routed != null) "${config.modelId} (via $routed)" else config.modelId
                        AiTestResult(
                            ok = true,
                            message = "Connected to $targetLabel in ${elapsedMs}ms.",
                            latencyMs = elapsedMs,
                        )
                    }
                }
                401 -> AiTestResult(
                    ok = false,
                    message = "API key rejected (HTTP 401). Check your key or sign in with OpenRouter again.",
                    latencyMs = elapsedMs,
                )
                402 -> AiTestResult(
                    ok = false,
                    message = "No OpenRouter credits remaining (HTTP 402). Pick 'Free auto-router' or add credits at openrouter.ai.",
                    latencyMs = elapsedMs,
                )
                404 -> AiTestResult(
                    ok = false,
                    message = "Model '${config.modelId}' not found (HTTP 404). Pick one of the model presets above.",
                    latencyMs = elapsedMs,
                )
                429 -> AiTestResult(
                    ok = false,
                    message = "Rate limited (HTTP 429). Free models allow 20 req/min — wait a moment and retry.",
                    latencyMs = elapsedMs,
                )
                else -> {
                    val detail = extractErrorMessage(response.body) ?: response.body.take(200)
                    AiTestResult(
                        ok = false,
                        message = "Endpoint returned HTTP ${response.status}: $detail",
                        latencyMs = elapsedMs,
                    )
                }
            }
        }
    }
}

private fun extractErrorMessage(body: String): String? = runCatching {
    val err = Json.parseToJsonElement(body).jsonObject["error"] ?: return@runCatching null
    (err as? kotlinx.serialization.json.JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
        ?: err.jsonPrimitive.contentOrNull
}.getOrNull()?.takeIf { it.isNotBlank() }
