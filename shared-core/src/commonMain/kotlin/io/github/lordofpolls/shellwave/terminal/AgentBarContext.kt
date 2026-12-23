package io.github.lordofpolls.shellwave.terminal

/**
 * Compact parsed action button surfaced on Row 1 of the Agent Deck when the terminal displays an
 * interactive numbered prompt or approval selector.
 */
data class AgentBarChoice(
    val label: String,
    val sendText: String,
)

/**
 * High-level interactive state of the bottom lines of the active terminal, used to adapt Row 1 of
 * the [KeyBar] Agent Deck without invoking an LLM.
 */
sealed interface AgentBarContext {
    data object Default : AgentBarContext
    data class NumberedChoices(val choices: List<AgentBarChoice>) : AgentBarContext
    data class YesNoPrompt(val defaultYes: Boolean? = null) : AgentBarContext
    data object PasswordPrompt : AgentBarContext
    data object Running : AgentBarContext
}

private val YES_NO_TOKEN_REGEX = Regex("""(?i)(\[y/n]|\(y/n\)|\[yes/no]|\(yes/no\))""")
private val PASSWORD_PROMPT_REGEX = Regex("""(?i)\b(?:password|passphrase|pin)\b[^.\n]*:\s*$""")
private val SPINNER_LINE_REGEX = Regex("""^[⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏◐◓◑◒\s]+$""")
private val RUNNING_STATUS_MARKERS = listOf(
    "esc to interrupt",
    "ctrl+c to interrupt",
    "thinking...",
    "thinking…",
    "working...",
    "working…",
    "generating...",
    "generating…",
    "executing...",
    "compiling...",
    "building...",
    "running...",
)

/**
 * Extracts compact numbered menu options from the bottom of terminal output (e.g. Claude/Codex
 * approval selectors). Rejects prose markdown lists and outputs with trailing narrative prose.
 */
fun extractNumberedChoices(text: String): List<AgentBarChoice> {
    val recent = text.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .takeLast(14)
    if (recent.size < 2) return emptyList()

    val lineRegex = Regex("^\\s*([❯›>*•-])?\\s*(\\d)([.)\\]])\\s+(.+)$")
    val bracketRegex = Regex("^\\s*([❯›>*•-])?\\s*\\[(\\d)]\\s+(.+)$")
    val navFooterRegex = Regex("(?i)(esc|enter|↑|↓|arrow|cancel|select|choose|confirm)")
    val headerCueRegex = Regex(
        "(?i)(?:\\?\\s*$|\\b(?:allow|approve|permission|select|choose|pick|option|confirm|proceed|edit|delete|action)\\b|^(?:bash|edit|write)\\()"
    )

    data class MenuCandidate(
        val num: Int,
        val desc: String,
        val lineIdx: Int,
        val hasCursor: Boolean,
        val hasDotSyntax: Boolean,
    )

    val candidates = mutableListOf<MenuCandidate>()
    var latestBlock = emptyList<MenuCandidate>()
    for (idx in recent.indices) {
        val line = recent[idx]
        val lineMatch = lineRegex.matchEntire(line)
        val bracketMatch = if (lineMatch == null) bracketRegex.matchEntire(line) else null
        if (lineMatch == null && bracketMatch == null) {
            if (candidates.size >= 2) {
                latestBlock = candidates.toList()
            }
            candidates.clear()
            continue
        }

        val cursorToken = (lineMatch?.groupValues?.get(1) ?: bracketMatch?.groupValues?.get(1)).orEmpty()
        val hasCursor = cursorToken in setOf("❯", "›", ">")
        val numStr = if (lineMatch != null) lineMatch.groupValues[2] else bracketMatch!!.groupValues[2]
        val hasDotSyntax = lineMatch != null && lineMatch.groupValues[3] == "."
        val desc = (if (lineMatch != null) lineMatch.groupValues[4] else bracketMatch!!.groupValues[3]).trim()

        val num = numStr.toIntOrNull() ?: continue
        if (desc.isEmpty()) continue
        if (candidates.isEmpty()) {
            if (num == 1) candidates += MenuCandidate(num, desc, idx, hasCursor, hasDotSyntax)
        } else if (num == candidates.last().num + 1 && candidates.size < 4) {
            candidates += MenuCandidate(num, desc, idx, hasCursor, hasDotSyntax)
        } else if (num == 1) {
            if (candidates.size >= 2) {
                latestBlock = candidates.toList()
            }
            candidates.clear()
            candidates += MenuCandidate(num, desc, idx, hasCursor, hasDotSyntax)
        }
    }
    if (candidates.size >= 2) {
        latestBlock = candidates.toList()
    }

    if (latestBlock.size < 2) return emptyList()

    // Reject prose markdown lists whose items are long explanations or multi-sentence paragraphs.
    if (latestBlock.any { c ->
            c.desc.length > 80 || c.desc.contains(" — ") || c.desc.contains(". ")
        }
    ) {
        return emptyList()
    }

    // Reject if conversational prose trails below the menu (allow at most 1 short navigation hint).
    val trailingLines = recent.drop(latestBlock.last().lineIdx + 1)
    if (trailingLines.size > 1 ||
        trailingLines.any { line -> line.length > 50 || !navFooterRegex.containsMatchIn(line) }
    ) {
        return emptyList()
    }

    // Plain `1. / 2.` markdown lists without a selector cursor must sit beneath an interactive header.
    val anyCursor = latestBlock.any { it.hasCursor }
    val allPlainDot = latestBlock.all { it.hasDotSyntax }
    if (allPlainDot && !anyCursor) {
        val firstIdx = latestBlock.first().lineIdx
        val headerWindow = recent.subList((firstIdx - 3).coerceAtLeast(0), firstIdx)
        if (headerWindow.none { headerCueRegex.containsMatchIn(it) }) {
            return emptyList()
        }
    }

    return latestBlock.map { c ->
        val shortDesc = if (c.desc.length <= 22) c.desc else c.desc.take(21).trimEnd() + "…"
        AgentBarChoice(label = "${c.num}: $shortDesc", sendText = c.num.toString())
    }
}

/**
 * Deterministically infers the best contextual [AgentBarContext] from the bottom lines of the
 * sanitized terminal screen buffer. Pure JVM logic with zero model latency.
 */
fun detectAgentBarContext(sanitizedTail: String): AgentBarContext {
    if (sanitizedTail.isBlank()) return AgentBarContext.Default

    val numberedOptions = extractNumberedChoices(sanitizedTail)
    if (numberedOptions.isNotEmpty()) {
        return AgentBarContext.NumberedChoices(choices = numberedOptions)
    }

    val strippedLines = TerminalTextSanitizer.stripTuiChrome(sanitizedTail)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .takeLast(4)

    for (line in strippedLines.takeLast(3).asReversed()) {
        if (PASSWORD_PROMPT_REGEX.containsMatchIn(line) ||
            line.contains("passphrase", ignoreCase = true)
        ) {
            return AgentBarContext.PasswordPrompt
        }
    }

    for (line in strippedLines.asReversed()) {
        val match = YES_NO_TOKEN_REGEX.find(line)
        if (match != null) {
            val token = match.value
            val defaultYes = when {
                token.contains("Y/n") || token.contains("Yes/no") -> true
                token.contains("y/N") || token.contains("yes/No") -> false
                else -> null
            }
            return AgentBarContext.YesNoPrompt(defaultYes = defaultYes)
        }
    }

    val rawTail = sanitizedTail.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .takeLast(6)

    val isRunning = rawTail.any { line ->
        SPINNER_LINE_REGEX.matches(line) ||
            RUNNING_STATUS_MARKERS.any { marker -> line.contains(marker, ignoreCase = true) }
    }
    if (isRunning) return AgentBarContext.Running

    return AgentBarContext.Default
}
