package io.github.lordofpolls.shellwave.core.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Provider kinds for [AiProviderConfig] (data-model.md §3). */
enum class AiProviderType { DISABLED, OPENROUTER, CUSTOM_OPENAI_COMPATIBLE }

/**
 * Opt-in remote/local AI configuration (data-model.md §3): both features default off,
 * remote endpoints must be HTTPS (loopback exempt), and enabling automatic digests
 * against a non-loopback endpoint requires explicit [remoteDigestConfirmed].
 */
data class AiProviderConfig(
    val providerType: AiProviderType = AiProviderType.DISABLED,
    val baseUrl: String = "",
    val modelId: String = "",
    val promptRefinementEnabled: Boolean = false,
    val autoSessionDigestEnabled: Boolean = false,
    val remoteDigestConfirmed: Boolean = false,
) {
    val isLoopbackBaseUrl: Boolean get() = isLoopbackUrl(baseUrl)

    /** Human-readable validation problem, or null when usable. */
    fun validationError(): String? {
        if (providerType == AiProviderType.DISABLED) return null
        if (baseUrl.isBlank()) return "AI endpoint URL is required"
        if (modelId.isBlank()) return "AI model id is required"
        if (!isLoopbackBaseUrl && !baseUrl.startsWith("https://", ignoreCase = true)) {
            return "Non-local AI endpoints must use HTTPS"
        }
        if (autoSessionDigestEnabled && !isLoopbackBaseUrl && !remoteDigestConfirmed) {
            return "Automatic session digests to a remote endpoint require explicit confirmation"
        }
        return null
    }

    companion object {
        fun isLoopbackUrl(url: String): Boolean {
            val host = url.substringAfter("://", "")
                .substringBefore('/').substringBefore(':')
                .trim('[', ']')
                .lowercase()
            return host == "localhost" || host == "::1" || host.startsWith("127.")
        }
    }
}

/** One generation call, carrying the knobs the existing Nano callers already pass. */
data class TextGenerationRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val maxTokens: Int,
    val temperature: Float? = null,
    val topK: Int? = null,
    val allowThinking: Boolean = false,
)

data class TextGenerationResult(
    val text: String? = null,
    /** Set when generation was unavailable; [text] is null in that case. */
    val unavailableNotice: String? = null,
    /** Display label of the model that produced [text] (e.g. "Gemini Nano"), if known. */
    val modelLabel: String? = null,
)

/**
 * Unified text generation (contracts/platform-interfaces.md §8, T051): replaces direct
 * `NanoClientManager` calls in `PromptRefiner` and `AgentDigestModel`. Android’s
 * implementation wraps Gemini Nano; desktop’s is the opt-in OpenAI-compatible backend
 * (T052) and is disabled by default.
 */
interface TextGenerationBackend {
    suspend fun isConfiguredAndReady(): Boolean

    suspend fun generateText(
        request: TextGenerationRequest,
        onProgress: (String) -> Unit = {},
        onPartialText: ((String) -> Unit)? = null,
    ): TextGenerationResult
}

/** Always-unavailable backend for builds/features with no AI configured (the desktop default). */
object DisabledTextGenerationBackend : TextGenerationBackend {
    override suspend fun isConfiguredAndReady(): Boolean = false

    override suspend fun generateText(
        request: TextGenerationRequest,
        onProgress: (String) -> Unit,
        onPartialText: ((String) -> Unit)?,
    ): TextGenerationResult = TextGenerationResult(unavailableNotice = "AI text generation is not enabled.")

    /** Observable config holder for UI/settings wiring. */
    val config: StateFlow<AiProviderConfig> = MutableStateFlow(AiProviderConfig())
}
