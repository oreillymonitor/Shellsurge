package io.github.lordofpolls.shellwave.ssh

import io.github.lordofpolls.shellwave.core.db.entities.HostEntity

const val DEFAULT_TMUX_SESSION_NAME = "shellsurge"
const val MAX_TMUX_SESSION_NAME_LENGTH = 64

private val TMUX_SESSION_NAME_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
private val TRAILING_NUMBER_SUFFIX_REGEX = Regex("^(.+)-(\\d+)$")

/**
 * Returns a human-readable validation error for [raw], or `null` when valid.
 * Blank input is valid and means [DEFAULT_TMUX_SESSION_NAME].
 */
fun validateTmuxSessionName(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.length > MAX_TMUX_SESSION_NAME_LENGTH) {
        return "Must be $MAX_TMUX_SESSION_NAME_LENGTH characters or fewer"
    }
    if (!TMUX_SESSION_NAME_REGEX.matches(trimmed)) {
        return "Use only letters, numbers, hyphens, and underscores"
    }
    return null
}

/**
 * Trims [raw] and maps null, blank, or [DEFAULT_TMUX_SESSION_NAME] to `null`.
 */
fun normalizeTmuxSessionName(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == DEFAULT_TMUX_SESSION_NAME) return null
    return trimmed
}

/**
 * Effective tmux session name for [raw], defaulting to [DEFAULT_TMUX_SESSION_NAME].
 */
fun resolveTmuxSessionName(raw: String?): String =
    normalizeTmuxSessionName(raw) ?: DEFAULT_TMUX_SESSION_NAME

/**
 * Non-default tmux session name for badges/labels, or `null` when blank or default.
 */
fun customTmuxSessionName(raw: String?): String? = normalizeTmuxSessionName(raw)

/**
 * Appends the custom tmux session name to [baseLabel] for compact single-line UI
 * (tabs, chip rail, notifications) unless [baseLabel] already contains it as a token.
 */
fun formatCompactSessionLabel(
    baseLabel: String,
    tmuxSessionName: String?,
    resilientSession: Boolean = true,
): String {
    if (!resilientSession) return baseLabel
    val custom = customTmuxSessionName(tmuxSessionName) ?: return baseLabel
    val tokenRegex = Regex("(?i)(^|[^A-Za-z0-9])${Regex.escape(custom)}($|[^A-Za-z0-9])")
    return if (tokenRegex.containsMatchIn(baseLabel)) baseLabel else "$baseLabel · $custom"
}

/**
 * Matches a live session to a saved [host] by hostId, resilience mode, and effective tmux name.
 */
fun matchesSavedHostSession(
    host: HostEntity,
    sessionHostId: Long?,
    sessionResilient: Boolean,
    sessionTmuxName: String?,
): Boolean {
    if (sessionHostId != host.id) return false
    return if (host.resilientSession) {
        sessionResilient &&
            resolveTmuxSessionName(sessionTmuxName) == resolveTmuxSessionName(host.tmuxSessionName)
    } else {
        !sessionResilient
    }
}

/**
 * Computes the tmux session name for a duplicated copy of [source], auto-suffixing to avoid
 * collisions with resilient hosts sharing the same hostname and port.
 */
fun nextDuplicatedTmuxSessionName(
    source: HostEntity,
    existingHosts: List<HostEntity>,
): String? {
    if (!source.resilientSession) return normalizeTmuxSessionName(source.tmuxSessionName)

    val sourceHost = source.hostname.trim().lowercase()
    val used = (existingHosts + source)
        .filter { it.resilientSession && it.hostname.trim().lowercase() == sourceHost && it.port == source.port }
        .map { resolveTmuxSessionName(it.tmuxSessionName) }
        .toSet()

    val current = resolveTmuxSessionName(source.tmuxSessionName)
    val match = TRAILING_NUMBER_SUFFIX_REGEX.matchEntire(current)
    val parsedSuffix = match?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it > 0 }
    val base = if (parsedSuffix != null) match.groupValues[1] else current
    var n = if (parsedSuffix != null) parsedSuffix + 1 else 2

    while (true) {
        val suffix = "-$n"
        val maxBaseLen = (MAX_TMUX_SESSION_NAME_LENGTH - suffix.length).coerceAtLeast(1)
        val candidate = "${base.take(maxBaseLen)}$suffix"
        if (candidate !in used) return candidate
        n++
    }
}
