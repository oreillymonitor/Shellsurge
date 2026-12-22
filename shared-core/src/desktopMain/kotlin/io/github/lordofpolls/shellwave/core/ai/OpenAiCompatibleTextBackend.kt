package io.github.lordofpolls.shellwave.core.ai

import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
        val body = buildJsonObject {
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
            put("max_tokens", request.maxTokens)
            request.temperature?.let { put("temperature", it.toDouble()) }
            put("stream", false)
        }.toString()

        val response = runCatching { exchange.execute(url, headers, body) }
            .getOrElse { e ->
                return@withContext TextGenerationResult(
                    unavailableNotice = "AI request failed: ${e.message ?: e.javaClass.simpleName}"
                )
            }
        if (response.status !in 200..299) {
            return@withContext TextGenerationResult(
                unavailableNotice = "AI endpoint returned HTTP ${response.status}: ${response.body.take(200)}"
            )
        }
        val content = runCatching {
            val obj = Json.parseToJsonElement(response.body).jsonObject
            obj["choices"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        if (content.isNullOrBlank()) {
            TextGenerationResult(unavailableNotice = "AI endpoint returned no content.")
        } else {
            onPartialText?.invoke(content)
            TextGenerationResult(text = content, modelLabel = config.modelId)
        }
    }

    companion object {
        /** Accepts a bare `…/v1` base or a full `…/chat/completions` URL. */
        fun normalizeChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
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
