package io.github.lordofpolls.shellwave.core.ai

import io.github.lordofpolls.shellwave.core.prefs.AgentCli
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class PromptRefineResult(
    val text: String,
    val statusNotice: String?,
)

/**
 * Pure, backend-agnostic prompt refiner and voice-macro helpers shared across Android and Linux
 * desktop. Android passes Gemini Nano via [TextGenerationBackend]; desktop passes
 * `OpenAiCompatibleTextBackend` (or [DisabledTextGenerationBackend] for rule-based fallback).
 */
object PromptRefinerCore {

    val REFINE_SYSTEM_INSTRUCTION =
        "You are a technical editor. Polish and refine the user's draft into a clear, concise, well-structured instruction. " +
            "Fix grammar and awkward phrasing, remove spoken filler words, use short bullet points if there are multiple tasks, " +
            "preserve every file path, identifier, flag, and slash command verbatim, and do not invent new requirements. " +
            "Reply with only the refined text."

    val SHELL_CMD_SYSTEM_INSTRUCTION =
        "Translate the user's task into one safe POSIX/Linux shell command. " +
            "Reply with only the raw one-line command, with no markdown, backticks, explanation, or leading $."

    private val MODEL_REFUSAL_PHRASES = listOf(
        "provided no ",
        "did not provide",
        "didn't provide",
        "nothing was provided",
        "was not provided",
        "not provided to",
        "no facts",
        "no turn",
        "no terminal output",
        "no output to summarize",
        "no text to summarize",
        "no content to summarize",
        "no draft",
        "no request",
        "no input provided",
        "missing input",
        "empty input",
        "cannot summarize",
        "can't summarize",
        "unable to summarize",
        "i cannot ",
        "i can't ",
        "as an ai",
        "please provide",
        "provide the terminal",
        "provide a draft",
        "provide a request",
    )

    private val ECHO_LEAK_PHRASES = listOf(
        "you are a technical editor",
        "polish and refine the user's draft",
        "reply with only the refined text",
        "you are a text editor",
        "rewrite the user's",
        "rewrite this rough draft",
        "remove spoken filler words",
        "preserve every file path",
        "keep every exact file path",
        "do not invent new steps",
        "do not add new files",
        "reply with only the rewritten",
        "output only the rewritten",
        "coding-agent prompt",
        "prompt for a coding agent",
        "translate the user's task into one safe",
        "reply with only the raw one-line command",
        "convert the user's request into a single safe",
        "no markdown, backticks, explanation",
        "no intro or labels",
    )

    private val ECHO_STOPWORDS = setOf(
        "the", "and", "for", "with", "not", "into", "from",
        "this", "that", "you", "are", "only", "all", "one",
    )

    private val TOKEN_REGEX = Regex("[a-z0-9_./-]+")

    fun buildRefineUserPrompt(draft: String): String =
        "Original:\n$draft\n\nRewritten:"

    fun buildShellCmdUserPrompt(request: String): String =
        "Task:\n$request\n\nCommand:"

    /**
     * Maps recognized speech to an explicit terminal quick-reply token (`"y"`, `"n"`, `"1"`..`"4"`,
     * or `""` for Enter), or `null` when the phrase is freeform speech.
     */
    fun resolveVoiceQuickReply(spoken: String): String? {
        val lower = spoken.trim().lowercase(Locale.ROOT)
        return when {
            lower in setOf("yes", "yeah", "yep", "proceed", "approve", "ok", "okay", "sure", "continue") -> "y"
            lower in setOf("no", "nope", "cancel", "deny", "abort", "stop") -> "n"
            lower in setOf("option 1", "one", "first", "1") -> "1"
            lower in setOf("option 2", "two", "second", "2") -> "2"
            lower in setOf("option 3", "three", "third", "3") -> "3"
            lower in setOf("option 4", "four", "fourth", "4") -> "4"
            lower in setOf("enter", "return") -> ""
            else -> null
        }
    }

    /**
     * Converts common spoken phrases into markdown structure and agent-aware CLI slash commands.
     */
    fun applyVoiceMacros(text: String, activeAgent: AgentCli? = null): String {
        val modelSlash = if (activeAgent == AgentCli.OPENCODE) "/models" else "/model"
        var result = text
        val macros = listOf(
            Regex("(?i)\\b(slash\\s*models?)\\b") to modelSlash,
            Regex("(?i)\\b(slash\\s*usage)\\b") to "/usage",
            Regex("(?i)\\b(slash\\s*goal)\\b") to "/goal",
            Regex("(?i)\\b(slash\\s*plan)\\b") to "/plan",
            Regex("(?i)\\b(slash\\s*compact)\\b") to "/compact",
            Regex("(?i)\\b(slash\\s*clear)\\b") to "/clear",
            Regex("(?i)\\b(slash\\s*diff)\\b") to "/diff",
            Regex("(?i)\\b(slash\\s*review)\\b") to "/review",
            Regex("(?i)\\b(slash\\s*undo)\\b") to "/undo",
            Regex("(?i)\\b(slash\\s*cost)\\b") to "/cost",
            Regex("(?i)\\b(slash\\s*resume)\\b") to "/resume",
            Regex("(?i)\\b(slash\\s*init)\\b") to "/init",
            Regex("(?i)\\b(slash\\s*status)\\b") to "/status",
            Regex("(?i)\\b(slash\\s*help)\\b") to "/help",
            Regex("(?i)\\b(slash\\s*browser)\\b") to "/browser",
            Regex("(?i)\\b(slash\\s*grill\\s*me)\\b") to "/grill-me",
            Regex("(?i)\\b(slash\\s*boost)\\b") to "/boost",
            Regex("(?i)\\b(slash\\s*learn)\\b") to "/learn",
            Regex("(?i)\\b(new\\s*paragraph)\\b") to "\n\n",
            Regex("(?i)\\b(new\\s*line)\\b") to "\n",
            Regex("(?i)\\b(bullet\\s*point|bullet)\\b") to "\n- ",
        )
        for ((regex, replacement) in macros) {
            result = regex.replace(result, replacement)
        }
        return result
    }

    fun isModelRefusal(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 4) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        return MODEL_REFUSAL_PHRASES.any { lower.contains(it) }
    }

    fun cleanRefinedOutput(raw: String): String {
        var cleaned = raw.trim()
        val labelMatch = Regex("(?im)^\\s*(?:rewritten|cleaned|edited|polished|refined(?:\\s+prompt)?|output)\\s*:\\s*")
            .findAll(cleaned)
            .lastOrNull()
        if (labelMatch != null) {
            val precedingLower = cleaned.substring(0, labelMatch.range.first).trimStart().lowercase(Locale.ROOT)
            val looksEchoedBlock = precedingLower.contains("original:") ||
                precedingLower.startsWith("you are a technical editor") ||
                precedingLower.startsWith("you are a text editor") ||
                precedingLower.startsWith("rewrite") ||
                precedingLower.startsWith("draft:")
            if (looksEchoedBlock) {
                cleaned = cleaned.substring(labelMatch.range.last + 1).trim()
            }
        }
        cleaned = cleaned
            .replace(Regex("(?is)</?(?:draft|output|prompt|response|original|rewritten)>"), "")
            .replace(
                Regex("(?i)^(?:output|refined(?:\\s+prompt)?|prompt|rewrite|rewritten|cleaned(?:\\s+message)?|edited(?:\\s+message)?|polished(?:\\s+message)?)\\s*:\\s*"),
                "",
            )
            .trim()
        if (cleaned.startsWith("\"\"\"") && cleaned.endsWith("\"\"\"") && cleaned.length >= 6) {
            cleaned = cleaned.substring(3, cleaned.length - 3).trim()
        } else if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length >= 2) {
            cleaned = cleaned.substring(1, cleaned.length - 1).trim()
        }
        return cleaned
    }

    fun stripShellCommandFormatting(raw: String): String {
        var cleaned = raw.trim()
            .replace(Regex("(?is)</?(?:request|command|output)>"), "")
            .replace(Regex("(?i)^(?:command|output)\\s*:\\s*"), "")
            .trim()
        cleaned = cleaned
            .replace(Regex("^```[a-zA-Z0-9_-]*\\s*\\n?"), "")
            .replace(Regex("\\n?```\\s*$"), "")
            .trim()
        if (cleaned.startsWith("`") && cleaned.endsWith("`") && cleaned.length >= 2 && cleaned.count { it == '`' } == 2) {
            cleaned = cleaned.substring(1, cleaned.length - 1).trim()
        }
        cleaned = cleaned.replaceFirst(Regex("^(\\$|#)\\s+"), "")
        return cleaned.trim()
    }

    fun isPromptEcho(
        candidate: String,
        originalInput: String,
        systemInstruction: String = REFINE_SYSTEM_INSTRUCTION,
    ): Boolean {
        val candidateLower = candidate.trim().lowercase(Locale.ROOT)
        if (candidateLower.isBlank()) return false
        val originalLower = originalInput.trim().lowercase(Locale.ROOT)
        val systemLower = systemInstruction.trim().lowercase(Locale.ROOT)

        if (ECHO_LEAK_PHRASES.any { phrase -> phrase in candidateLower && phrase !in originalLower }) {
            return true
        }

        val systemClauses = systemLower
            .split(Regex("[.\\n]+"))
            .map { it.trim() }
            .filter { it.length >= 20 }
        if (systemClauses.any { clause -> clause in candidateLower && clause !in originalLower }) {
            return true
        }

        fun tokenize(text: String): List<String> =
            TOKEN_REGEX.findAll(text)
                .map { it.value }
                .filter { it.length >= 3 && it !in ECHO_STOPWORDS }
                .toList()

        val origTokens = tokenize(originalLower).toSet()
        val sysTokens = tokenize(systemLower).toSet()
        val leakedVocab = sysTokens - origTokens
        val candTokens = tokenize(candidateLower)
        if (candTokens.size >= 4) {
            val leakedCount = candTokens.count { it in leakedVocab }
            if (leakedCount >= 4 && leakedCount.toDouble() / candTokens.size >= 0.40) {
                return true
            }
        }
        return false
    }

    /**
     * Refines a prompt via [backend], falling back cleanly to [smartClean] when the backend is
     * disabled, unavailable, or produces a refused/echoed output.
     */
    suspend fun refinePrompt(
        rawInput: String,
        activeAgent: AgentCli? = null,
        backend: TextGenerationBackend = DisabledTextGenerationBackend,
        onProgress: (String) -> Unit = {},
        onPartialText: ((String) -> Unit)? = null,
    ): PromptRefineResult = withContext(Dispatchers.IO) {
        val withMacros = applyVoiceMacros(rawInput, activeAgent).trim()
        if (withMacros.isBlank()) return@withContext PromptRefineResult(withMacros, null)

        onProgress("Refining prompt…")
        val outcome = backend.generateText(
            request = TextGenerationRequest(
                systemPrompt = REFINE_SYSTEM_INSTRUCTION,
                userPrompt = buildRefineUserPrompt(withMacros),
                temperature = 0.2f,
                topK = 16,
                maxTokens = 256,
                allowThinking = false,
            ),
            onProgress = onProgress,
            onPartialText = onPartialText?.let { callback ->
                { partial ->
                    val cleaned = cleanRefinedOutput(partial)
                    if (
                        cleaned.isNotBlank() &&
                        !isModelRefusal(cleaned) &&
                        !isPromptEcho(cleaned, withMacros, REFINE_SYSTEM_INSTRUCTION)
                    ) {
                        callback(cleaned)
                    }
                }
            },
        )

        val output = outcome.text?.let(::cleanRefinedOutput)?.takeIf {
            it.isNotBlank() &&
                !isModelRefusal(it) &&
                !isPromptEcho(it, withMacros, REFINE_SYSTEM_INSTRUCTION)
        }
        if (output != null) {
            val label = outcome.modelLabel ?: "AI"
            return@withContext PromptRefineResult(output, "Polished with $label")
        }

        val wasFiltered = !outcome.text.isNullOrBlank()
        val notice = if (wasFiltered) {
            "AI output filtered; used smart formatting."
        } else {
            val reason = outcome.unavailableNotice?.trim()
            if (reason.isNullOrEmpty()) "AI unavailable; used smart formatting."
            else "$reason Used smart formatting."
        }
        PromptRefineResult(smartClean(withMacros), notice)
    }

    /**
     * Translates a natural-language task description into a single POSIX/Linux shell command.
     */
    suspend fun generateShellCommand(
        rawInput: String,
        backend: TextGenerationBackend = DisabledTextGenerationBackend,
        onProgress: (String) -> Unit = {},
        onPartialText: ((String) -> Unit)? = null,
    ): PromptRefineResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return@withContext PromptRefineResult(trimmed, null)

        onProgress("Translating to shell command…")
        val outcome = backend.generateText(
            request = TextGenerationRequest(
                systemPrompt = SHELL_CMD_SYSTEM_INSTRUCTION,
                userPrompt = buildShellCmdUserPrompt(trimmed),
                temperature = 0.0f,
                topK = 5,
                maxTokens = 96,
                allowThinking = true,
            ),
            onProgress = onProgress,
            onPartialText = onPartialText?.let { callback ->
                { partial ->
                    val cleaned = stripShellCommandFormatting(partial)
                    if (
                        cleaned.isNotBlank() &&
                        !isModelRefusal(cleaned) &&
                        !isPromptEcho(cleaned, trimmed, SHELL_CMD_SYSTEM_INSTRUCTION)
                    ) {
                        callback(cleaned)
                    }
                }
            },
        )

        val cmd = outcome.text?.let(::stripShellCommandFormatting)?.takeIf {
            it.isNotBlank() &&
                !isModelRefusal(it) &&
                !isPromptEcho(it, trimmed, SHELL_CMD_SYSTEM_INSTRUCTION)
        }
        if (cmd != null) {
            val label = outcome.modelLabel ?: "AI"
            return@withContext PromptRefineResult(cmd, "Generated shell command ($label)")
        }

        val wasFiltered = !outcome.text.isNullOrBlank()
        val notice = if (wasFiltered) {
            "AI output filtered; try rephrasing the command request."
        } else {
            outcome.unavailableNotice ?: "AI backend unavailable."
        }
        PromptRefineResult(trimmed, notice)
    }

    fun smartClean(input: String): String {
        var text = input

        val introFillers = listOf(
            Regex("(?i)^\\s*(?:(?:hey|so|basically|um|uh|can you|could you|please|i want to|i need to|what if we|how about we)[,\\s]+)+"),
            Regex("(?i)\\b(you know|like I said|I mean|as well|sort of|kind of)\\b[,\\s]*"),
            Regex("(?i)\\b(um|uh|er|ah)\\b[,\\s]*"),
        )
        for (filler in introFillers) {
            text = filler.replace(text, "")
        }

        if (!text.contains("\n-") && !text.contains("\n*")) {
            val stepDelimiters = Regex("(?i)\\s+(and also|and then|and please|also make sure to|also make sure that|also)\\s+")
            if (stepDelimiters.containsMatchIn(text)) {
                val parts = text.split(stepDelimiters).map { it.trim().trimEnd(',', ';') }.filter { it.isNotBlank() }
                if (parts.size > 1) {
                    val header = parts.first().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    val bullets = parts.drop(1).joinToString("\n") { step ->
                        "- " + step.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    }
                    return "$header:\n$bullets"
                }
            }
        }

        return text.split("\n").joinToString("\n") { line ->
            line.trim().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }.trim()
    }
}
