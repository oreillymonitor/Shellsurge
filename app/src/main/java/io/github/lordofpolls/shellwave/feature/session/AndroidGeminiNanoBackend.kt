package io.github.lordofpolls.shellwave.feature.session

import android.content.Context
import com.google.mlkit.genai.common.FeatureStatus
import io.github.lordofpolls.shellwave.core.ai.TextGenerationBackend
import io.github.lordofpolls.shellwave.core.ai.TextGenerationRequest
import io.github.lordofpolls.shellwave.core.ai.TextGenerationResult

/**
 * Android [TextGenerationBackend] over ML Kit Gemini Nano via `NanoClientManager`
 * (T051): the default backend for `PromptRefiner`/`AgentDigestModel` on Android,
 * preserving their existing context/temperature/topK/thinking/streaming behavior.
 * A null [context] keeps NanoClientManager's own default-tier fallback.
 */
class AndroidGeminiNanoBackend(
    private val context: Context? = null,
) : TextGenerationBackend {

    override suspend fun isConfiguredAndReady(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            NanoClientManager.inspectDiagnostics(ctx).status == FeatureStatus.AVAILABLE
        }.getOrDefault(false)
    }

    override suspend fun generateText(
        request: TextGenerationRequest,
        onProgress: (String) -> Unit,
        onPartialText: ((String) -> Unit)?,
    ): TextGenerationResult {
        val outcome = NanoClientManager.generateText(
            context = context,
            systemInstruction = request.systemPrompt,
            userText = request.userPrompt,
            temperature = request.temperature ?: 0.2f,
            topK = request.topK ?: 16,
            maxOutputTokens = request.maxTokens,
            allowThinking = request.allowThinking,
            onProgress = onProgress,
            onPartialText = onPartialText,
        )
        return TextGenerationResult(
            text = outcome.text,
            unavailableNotice = outcome.unavailableNotice,
            modelLabel = outcome.baseModelName,
        )
    }
}
