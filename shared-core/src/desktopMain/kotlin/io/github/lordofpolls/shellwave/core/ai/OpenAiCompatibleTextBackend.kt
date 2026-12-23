package io.github.lordofpolls.shellwave.core.ai

import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration

/** One HTTP exchange against an OpenAI-compatible endpoint (injectable for tests). */
fun interface HttpExchange {
    fun execute(url: String, headers: Map<String, String>, body: String): HttpExchangeResponse
}

data class HttpExchangeResponse(val status: Int, val body: String)

/**
 * Opt-in OpenAI-compatible text generation for desktop (T052): OpenRouter and local
 * Ollama/LM Studio-style endpoints over the JDK `HttpClient`, zero new dependencies.
 * Disabled by default ([AiProviderConfig] toggles both default off); API keys come from
 * the vault via [apiKeyProvider] (see [AiApiKeyStore]) and are never stored in prefs.
 * HTTPS is enforced for non-loopback endpoints before any request is made.
 */
class OpenAiCompatibleTextBackend(
    private val configProvider: () -> AiProviderConfig,
    private val apiKeyProvider: suspend () -> String?,
    private val exchange: HttpExchange = JdkHttpExchange(),
) : TextGenerationBackend {

    override suspend fun isConfiguredAndReady(): Boolean {
        val config = configProvider()
        if (config.providerType == AiProviderType.DISABLED) return false
        if (config.validationError() != null) return false
        if (config.providerType == AiProviderType.OPENROUTER && apiKeyProvider() == null) return false
        return true
    }

    override suspend fun generateText(
        request: TextGenerationRequest,
        onProgress: (String) -> Unit,
        onPartialText: ((String) -> Unit)?,
    ): TextGenerationResult = withContext(Dispatchers.IO) {
        val config = configProvider()
        if (config.providerType == AiProviderType.DISABLED) {
            return@withContext TextGenerationResult(unavailableNotice = "AI text generation is not enabled.")
        }
        config.validationError()?.let { problem ->
            return@withContext TextGenerationResult(unavailableNotice = problem)
        }
        val apiKey = apiKeyProvider()
        if (config.providerType == AiProviderType.OPENROUTER && apiKey.isNullOrBlank()) {
            return@withContext TextGenerationResult(unavailableNotice = "AI API key is not set.")
        }
        onProgress("Generating with ${config.modelId}…")

        val url = normalizeChatCompletionsUrl(config.baseUrl)
        val headers = buildMap {
            put("Content-Type", "application/json")
            if (!apiKey.isNullOrBlank()) put("Authorization", "Bearer $apiKey")
            if (config.providerType == AiProviderType.OPENROUTER) put("X-Title", "ShellSurge")
        }
        val isOpenRouter = config.providerType == AiProviderType.OPENROUTER
        val isFreeOpenRouter = isOpenRouter &&
            (config.modelId == OPENROUTER_DEFAULT_MODEL || config.modelId.endsWith(":free"))
        val initialMaxTokens = if (isFreeOpenRouter) maxOf(request.maxTokens, 1024) else request.maxTokens
        var reasoningEffort: String? = if (isFreeOpenRouter) "low" else null
        var excludeReasoning = isOpenRouter && (isFreeOpenRouter || !request.allowThinking)

        fun sendAttempt(maxTokens: Int, effort: String?, exclude: Boolean): HttpExchangeResponse =
            exchange.execute(
                url,
                headers,
                buildRequestBody(
                    config = config,
                    request = request,
                    maxTokens = maxTokens,
                    reasoningEffort = effort,
                    excludeReasoning = exclude,
                ),
            )

        var response = runCatching { sendAttempt(initialMaxTokens, reasoningEffort, excludeReasoning) }
            .getOrElse { e ->
                return@withContext TextGenerationResult(
                    unavailableNotice = "AI request failed: ${e.message ?: e.javaClass.simpleName}"
                )
            }
        if (response.status == 400 && isOpenRouter &&
            (reasoningEffort != null || excludeReasoning) &&
            response.body.contains("reasoning", ignoreCase = true)
        ) {
            reasoningEffort = null
            excludeReasoning = false
            response = runCatching { sendAttempt(initialMaxTokens, null, false) }
                .getOrElse { e ->
                    return@withContext TextGenerationResult(
                        unavailableNotice = "AI request failed: ${e.message ?: e.javaClass.simpleName}"
                    )
                }
        }
        if (response.status !in 200..299) {
            return@withContext TextGenerationResult(
                unavailableNotice = "AI endpoint returned HTTP ${response.status}: ${response.body.take(200)}"
            )
        }
        var parsed = parseCompletionResponse(response.body)
        if (parsed.errorMessage != null) {
            return@withContext TextGenerationResult(
                unavailableNotice = "AI endpoint error: ${parsed.errorMessage}"
            )
        }
        if (parsed.content.isNullOrBlank() && (parsed.finishReason == "length" || parsed.hasReasoning)) {
            val retryMaxTokens = maxOf(initialMaxTokens * 4, 2048)
            val retryEffort = if (isOpenRouter) "low" else null
            val retryExclude = isOpenRouter
            val retryResponse = runCatching { sendAttempt(retryMaxTokens, retryEffort, retryExclude) }
                .getOrElse { e ->
                    return@withContext TextGenerationResult(
                        unavailableNotice = "AI request failed: ${e.message ?: e.javaClass.simpleName}"
                    )
                }
            if (retryResponse.status in 200..299) {
                parsed = parseCompletionResponse(retryResponse.body)
                if (parsed.errorMessage != null) {
                    return@withContext TextGenerationResult(
                        unavailableNotice = "AI endpoint error: ${parsed.errorMessage}"
                    )
                }
            }
        }
        val content = parsed.content
        val effectiveModel = parsed.responseModel ?: config.modelId
        if (content.isNullOrBlank()) {
            val notice = when {
                parsed.finishReason == "length" || parsed.hasReasoning ->
                    "Model '$effectiveModel' ran out of tokens while reasoning. Retry or pick a fast model like Gemini 2.5 Flash."
                parsed.finishReason == "content_filter" ->
                    "Model '$effectiveModel' filtered this response."
                else ->
                    "AI endpoint returned no content (model: $effectiveModel, finish_reason: ${parsed.finishReason ?: "none"})."
            }
            TextGenerationResult(unavailableNotice = notice)
        } else {
            onPartialText?.invoke(content)
            TextGenerationResult(text = content, modelLabel = effectiveModel)
        }
    }

    internal data class ParsedCompletion(
        val content: String?,
        val finishReason: String?,
        val hasReasoning: Boolean,
        val errorMessage: String?,
        val responseModel: String?,
    )

    companion object {
        private val THINK_BLOCK_REGEX = Regex("""<think>[\s\S]*?</think>\s*""")

        /** Accepts a bare `…/v1` base or a full `…/chat/completions` URL. */
        fun normalizeChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
        }

        internal fun buildRequestBody(
            config: AiProviderConfig,
            request: TextGenerationRequest,
            maxTokens: Int,
            reasoningEffort: String? = null,
            excludeReasoning: Boolean = false,
        ): String = buildJsonObject {
            put("model", config.modelId)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", request.userPrompt)
                })
            })
            put("max_tokens", maxTokens)
            request.temperature?.let { put("temperature", it.toDouble()) }
            if (reasoningEffort != null || excludeReasoning) {
                put("reasoning", buildJsonObject {
                    if (reasoningEffort != null) put("effort", reasoningEffort)
                    if (excludeReasoning) put("exclude", true)
                })
            }
            put("stream", false)
        }.toString()

        internal fun parseCompletionResponse(body: String): ParsedCompletion {
            val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                ?: return ParsedCompletion(null, null, false, null, null)
            val responseModel = (obj["model"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

            val errEl = obj["error"]
            if (errEl != null && errEl !is kotlinx.serialization.json.JsonNull) {
                val errObj = errEl as? JsonObject
                val baseMsg = (errObj?.get("message") as? JsonPrimitive)?.contentOrNull
                    ?: (errEl as? JsonPrimitive)?.contentOrNull
                    ?: errEl.toString().take(200)
                val rawMeta = (errObj?.get("metadata") as? JsonObject)
                    ?.get("raw")
                    ?.let { (it as? JsonPrimitive)?.contentOrNull }
                    ?.takeIf { it.isNotBlank() }
                val message = if (rawMeta != null && baseMsg.contains("Provider returned error", ignoreCase = true)) {
                    "$baseMsg: ${rawMeta.take(200)}"
                } else {
                    baseMsg
                }
                return ParsedCompletion(null, null, false, message, responseModel)
            }

            val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return ParsedCompletion(null, null, false, null, responseModel)
            val finishReason = (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val message = choice["message"] as? JsonObject

            val rawContent = when (val contentEl = message?.get("content")) {
                is JsonPrimitive -> contentEl.contentOrNull
                is JsonArray -> contentEl.mapNotNull { part ->
                    ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                }.joinToString("").takeIf { it.isNotEmpty() }
                else -> null
            }?.takeIf { it.isNotBlank() }
                ?: (choice["text"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

            val cleanedContent = rawContent
                ?.replace(THINK_BLOCK_REGEX, "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }

            val hasReasoning = message != null && (
                !((message["reasoning"] as? JsonPrimitive)?.contentOrNull).isNullOrBlank() ||
                    !((message["reasoning_content"] as? JsonPrimitive)?.contentOrNull).isNullOrBlank() ||
                    (message["reasoning_details"] as? JsonArray)?.isNotEmpty() == true
                )

            return ParsedCompletion(
                content = cleanedContent,
                finishReason = finishReason,
                hasReasoning = hasReasoning,
                errorMessage = null,
                responseModel = responseModel,
            )
        }
    }
}

/** Default [HttpExchange] over the JDK HttpClient (60s request timeout). */
class JdkHttpExchange(
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .build(),
) : HttpExchange {
    override fun execute(url: String, headers: Map<String, String>, body: String): HttpExchangeResponse {
        val builder = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .POST(HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return HttpExchangeResponse(status = response.statusCode(), body = response.body() ?: "")
    }
}

/**
 * Vault-sealed storage for the AI API key (T052, data-model.md §2): the key is sealed with
 * [MasterKeyProvider] (alias `ai_api_key`) into `$XDG_DATA_HOME/shellsurge/ai_api_key.sealed`
 * (0600) and never written to prefs or included in config exports.
 */
class AiApiKeyStore(
    private val masterKey: MasterKeyProvider,
    private val sealedFile: File,
) {
    fun exists(): Boolean = sealedFile.exists()

    fun clear() {
        if (sealedFile.exists()) sealedFile.delete()
    }

    suspend fun load(): String? {
        if (!sealedFile.exists()) return null
        return runCatching {
            val raw = sealedFile.readBytes()
            require(raw.size > IV_BYTES) { "corrupt sealed AI key" }
            val box = SealedBox(
                iv = raw.copyOfRange(0, IV_BYTES),
                ciphertext = raw.copyOfRange(IV_BYTES, raw.size),
            )
            masterKey.unseal(ALIAS, box).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun save(apiKey: String) {
        val trimmed = apiKey.trim()
        require(trimmed.isNotEmpty()) { "API key must not be blank" }
        val box = masterKey.seal(ALIAS, trimmed.toByteArray(Charsets.UTF_8))
        sealedFile.parentFile?.mkdirs()
        val tmp = File(sealedFile.parentFile, sealedFile.name + ".tmp")
        tmp.writeBytes(box.iv + box.ciphertext)
        runCatching {
            Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
        if (!tmp.renameTo(sealedFile)) {
            tmp.copyTo(sealedFile, overwrite = true)
            tmp.delete()
        }
        runCatching {
            Files.setPosixFilePermissions(sealedFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
        logger.info("sealed AI API key stored at {}", sealedFile.absolutePath)
    }

    companion object {
        const val ALIAS = "ai_api_key"
        private const val IV_BYTES = 12
        private val logger = LoggerFactory.getLogger("AiApiKeyStore")
    }
}
