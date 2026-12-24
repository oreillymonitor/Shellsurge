package io.github.lordofpolls.shellwave.ssh

import io.github.lordofpolls.shellwave.core.util.posixQuote

/**
 * The line sent as a resilient session's first input.
 *
 * It tests `command -v tmux` first so a missing binary explains itself and leaves the login shell
 * running, instead of showing an empty terminal or a "tmux: not found" that reads as a broken
 * connection. `new -A` is the only invocation correct both times: plain `new` fails once the
 * session exists, which is the reattach-after-reconnect case, and plain `attach` fails on the first
 * connection. `exec` replaces the login shell instead of leaving it as a parent, so exiting tmux
 * does not strand an orphan behind it.
 *
 * The session name is fixed, not per-host, so it is one well-known name the user can attach to by
 * hand from any other terminal.
 */
const val RESILIENT_SESSION_BOOTSTRAP =
    "command -v tmux >/dev/null 2>&1 && exec tmux new -A -s shellsurge || " +
            "echo '[shellsurge] tmux not found on this host - staying in a plain shell.'"

/**
 * POSIX-quotes a per-host startup directory while expanding leading `~` via `"$HOME"`.
 */
fun quoteStartupDirectory(dir: String): String? {
    val clean = dir.replace("\r", "").replace("\n", "").trim()
    if (clean.isEmpty()) return null
    return when {
        clean == "~" -> "\"\$HOME\""
        clean.startsWith("~/") -> "\"\$HOME\"/" + posixQuote(clean.removePrefix("~/"))
        else -> posixQuote(clean)
    }
}

/**
 * Builds the first-line shell command combining optional resilient tmux attachment, startup
 * directory change, and auto-launch command. Returns null when nothing needs to run on connect.
 */
fun buildStartupBootstrap(
    resilientSession: Boolean,
    startupDirectory: String?,
    autoLaunchCommand: String?,
    tmuxSessionName: String? = null,
): String? {
    val quotedDir = startupDirectory?.let(::quoteStartupDirectory)
    val launchCmd = autoLaunchCommand
        ?.replace("\r", "")
        ?.replace("\n", "")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    if (!resilientSession) {
        return when {
            quotedDir != null && launchCmd != null -> "cd $quotedDir && $launchCmd"
            quotedDir != null -> "cd $quotedDir"
            launchCmd != null -> launchCmd
            else -> null
        }
    }

    val sessionName = resolveTmuxSessionName(tmuxSessionName)
    val quotedName = posixQuote(sessionName)
    val exactTarget = posixQuote("=$sessionName")

    if (quotedDir == null && launchCmd == null) {
        return if (sessionName == DEFAULT_TMUX_SESSION_NAME) {
            RESILIENT_SESSION_BOOTSTRAP
        } else {
            "command -v tmux >/dev/null 2>&1 && exec tmux new -A -s $quotedName || " +
                "echo '[shellsurge] tmux not found on this host - staying in a plain shell.'"
        }
    }

    val fallbackBody = when {
        quotedDir != null && launchCmd != null -> "cd $quotedDir && $launchCmd"
        quotedDir != null -> "cd $quotedDir"
        else -> launchCmd!!
    }
    val fallbackClause =
        "{ echo '[shellsurge] tmux not found on this host - staying in a plain shell.'; $fallbackBody; }"

    val tmuxNewClause = buildString {
        if (quotedDir != null) append("cd $quotedDir && ")
        if (launchCmd != null) {
            append("tmux new -d -s $quotedName && ")
            append("tmux send-keys -t $exactTarget -l ${posixQuote(launchCmd)} && ")
            append("tmux send-keys -t $exactTarget C-m && ")
            append("exec tmux attach -t $exactTarget")
        } else {
            append("exec tmux new -s $quotedName")
        }
    }

    return "if command -v tmux >/dev/null 2>&1; then " +
        "if tmux has-session -t $exactTarget 2>/dev/null; then exec tmux attach -t $exactTarget; " +
        "else $tmuxNewClause; fi; " +
        "else $fallbackClause; fi"
}
