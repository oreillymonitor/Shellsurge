package io.github.lordofpolls.shellwave.session

import io.github.lordofpolls.shellwave.core.util.posixQuote
import io.github.lordofpolls.shellwave.ssh.resolveTmuxSessionName

// ---- Listening ports inspector ------------------------------------------------------------------

data class RemoteListeningPort(
    val port: Int,
    val bindAddress: String,
    val processName: String?,
    val pid: Int?,
)

private const val PORT_MARKER_SS = "__SS__"
private const val PORT_MARKER_LSOF = "__LSOF__"
private const val PORT_MARKER_NETSTAT = "__NETSTAT__"
private const val PORT_MARKER_NONE = "__NONE__"

val REMOTE_LISTENING_PORTS_COMMAND: String = """
if command -v ss >/dev/null 2>&1; then
  echo "$PORT_MARKER_SS"
  ss -H -tlnp 2>/dev/null || ss -H -tln 2>/dev/null
elif command -v lsof >/dev/null 2>&1; then
  echo "$PORT_MARKER_LSOF"
  lsof -nP -iTCP -sTCP:LISTEN 2>/dev/null
elif command -v netstat >/dev/null 2>&1; then
  echo "$PORT_MARKER_NETSTAT"
  netstat -tlnp 2>/dev/null || netstat -tln 2>/dev/null
else
  echo "$PORT_MARKER_NONE"
fi
""".trimIndent()

private enum class RemotePortSource { NONE, SS, LSOF, NETSTAT }

private val SS_PROC_REGEX = Regex("""users:\(\("([^"]+)",pid=(\d+)""")
private val LSOF_ADDR_REGEX = Regex("""(\S+):(\d+)\s+\(LISTEN\)""")
private val NETSTAT_PID_PROG_REGEX = Regex("""(\d+)/(\S+)""")

fun parseRemoteListeningPorts(stdout: String): List<RemoteListeningPort> {
    var source = RemotePortSource.NONE
    val candidates = mutableListOf<RemoteListeningPort>()

    for (rawLine in stdout.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        when (line) {
            PORT_MARKER_SS -> { source = RemotePortSource.SS; continue }
            PORT_MARKER_LSOF -> { source = RemotePortSource.LSOF; continue }
            PORT_MARKER_NETSTAT -> { source = RemotePortSource.NETSTAT; continue }
            PORT_MARKER_NONE -> return emptyList()
        }
        val parsed = when (source) {
            RemotePortSource.SS -> parseSsLine(line)
            RemotePortSource.LSOF -> parseLsofLine(line)
            RemotePortSource.NETSTAT -> parseNetstatLine(line)
            RemotePortSource.NONE -> null
        }
        if (parsed != null && parsed.port in 1024..65535) {
            candidates += parsed
        }
    }

    val byPort = linkedMapOf<Int, RemoteListeningPort>()
    for (entry in candidates) {
        val existing = byPort[entry.port]
        if (existing == null || shouldReplacePort(existing, entry)) {
            byPort[entry.port] = entry
        }
    }
    return byPort.values.sortedBy { it.port }
}

private fun shouldReplacePort(existing: RemoteListeningPort, incoming: RemoteListeningPort): Boolean {
    if (existing.processName == null && incoming.processName != null) return true
    if (existing.processName != null && incoming.processName == null) return false
    return !isLoopbackBind(existing.bindAddress) && isLoopbackBind(incoming.bindAddress)
}

private fun isLoopbackBind(addr: String): Boolean {
    val clean = addr.trim('[', ']')
    return clean == "127.0.0.1" || clean == "::1" || clean == "localhost" || clean == "::ffff:127.0.0.1"
}

private fun splitHostPort(endpoint: String): Pair<String, Int>? {
    val clean = endpoint.trim()
    val colon = clean.lastIndexOf(':')
    if (colon <= 0 || colon == clean.lastIndex) return null
    val port = clean.substring(colon + 1).toIntOrNull() ?: return null
    return clean.substring(0, colon) to port
}

private fun parseSsLine(line: String): RemoteListeningPort? {
    val tokens = line.split(Regex("""\s+"""))
    if (tokens.size < 4 || !tokens[0].equals("LISTEN", ignoreCase = true)) return null
    val (addr, port) = splitHostPort(tokens[3]) ?: return null
    val match = SS_PROC_REGEX.find(line)
    val processName = match?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
    val pid = match?.groupValues?.get(2)?.toIntOrNull()
    return RemoteListeningPort(port = port, bindAddress = addr, processName = processName, pid = pid)
}

private fun parseLsofLine(line: String): RemoteListeningPort? {
    if (line.startsWith("COMMAND ", ignoreCase = true)) return null
    val addrMatch = LSOF_ADDR_REGEX.find(line) ?: return null
    val addr = addrMatch.groupValues[1]
    val port = addrMatch.groupValues[2].toIntOrNull() ?: return null
    val tokens = line.split(Regex("""\s+"""))
    if (tokens.size < 2) return null
    val processName = tokens[0].replace("\\x20", " ").takeIf { it.isNotBlank() }
    val pid = tokens[1].toIntOrNull()
    return RemoteListeningPort(port = port, bindAddress = addr, processName = processName, pid = pid)
}

private fun parseNetstatLine(line: String): RemoteListeningPort? {
    val tokens = line.split(Regex("""\s+"""))
    if (tokens.size < 6 || !tokens[0].startsWith("tcp", ignoreCase = true)) return null
    val listenIndex = tokens.indexOfFirst { it.equals("LISTEN", ignoreCase = true) }
    if (listenIndex < 4) return null
    val (addr, port) = splitHostPort(tokens[3]) ?: return null
    val progToken = tokens.getOrNull(listenIndex + 1).orEmpty()
    val match = NETSTAT_PID_PROG_REGEX.find(progToken)
    val pid = match?.groupValues?.get(1)?.toIntOrNull()
    val processName = match?.groupValues?.get(2)?.takeIf { it.isNotBlank() && it != "-" }
    return RemoteListeningPort(port = port, bindAddress = addr, processName = processName, pid = pid)
}

// ---- tmux inspector -----------------------------------------------------------------------------

data class RemoteTmuxPane(
    val sessionName: String,
    val windowIndex: Int,
    val paneIndex: Int,
    val title: String,
    val currentCommand: String,
    val currentPath: String,
    val active: Boolean,
)

data class RemoteTmuxWindow(
    val sessionName: String,
    val index: Int,
    val name: String,
    val active: Boolean,
    val bellFlag: Boolean,
    val activityFlag: Boolean,
    val panes: List<RemoteTmuxPane>,
)

data class RemoteTmuxSession(
    val name: String,
    val attached: Boolean,
    val windows: List<RemoteTmuxWindow>,
)

sealed class RemoteTmuxInspectResult {
    data class Available(val sessions: List<RemoteTmuxSession>) : RemoteTmuxInspectResult()
    data object NotInstalled : RemoteTmuxInspectResult()
    data object NoServer : RemoteTmuxInspectResult()
    data class Error(val message: String) : RemoteTmuxInspectResult()
}

private const val TMUX_NO_TMUX = "__NO_TMUX__"
private const val TMUX_NO_SERVER = "__NO_SERVER__"
private const val TMUX_SESSIONS = "__SESSIONS__"
private const val TMUX_WINDOWS = "__WINDOWS__"
private const val TMUX_PANES = "__PANES__"

val REMOTE_TMUX_INSPECT_COMMAND: String = """
if ! command -v tmux >/dev/null 2>&1; then
  echo "$TMUX_NO_TMUX"
  exit 0
fi
if ! tmux list-sessions >/dev/null 2>&1; then
  echo "$TMUX_NO_SERVER"
  exit 0
fi
echo "$TMUX_SESSIONS"
tmux list-sessions -F '#{session_name}	#{session_attached}'
echo "$TMUX_WINDOWS"
tmux list-windows -a -F '#{session_name}	#{window_index}	#{window_name}	#{window_active}	#{window_bell_flag}	#{window_activity_flag}'
echo "$TMUX_PANES"
tmux list-panes -a -F '#{session_name}	#{window_index}	#{pane_index}	#{pane_title}	#{pane_current_command}	#{pane_current_path}	#{pane_active}'
""".trimIndent()

private enum class TmuxSection { NONE, SESSIONS, WINDOWS, PANES }

private data class RawTmuxWindow(
    val sessionName: String,
    val index: Int,
    val name: String,
    val active: Boolean,
    val bellFlag: Boolean,
    val activityFlag: Boolean,
)

fun parseRemoteTmuxInspectOutput(
    stdout: String,
    stderr: String = "",
    exitCode: Int = 0,
): RemoteTmuxInspectResult {
    val lines = stdout.lineSequence().map { it.trimEnd('\r') }.toList()
    if (lines.any { it.trim() == TMUX_NO_TMUX }) return RemoteTmuxInspectResult.NotInstalled
    if (lines.any { it.trim() == TMUX_NO_SERVER }) return RemoteTmuxInspectResult.NoServer

    val hasSessionsMarker = lines.any { it.trim() == TMUX_SESSIONS }
    if (exitCode != 0 && !hasSessionsMarker) {
        val message = stderr.ifBlank { stdout }.trim().ifBlank { "tmux exited with code $exitCode" }
        return RemoteTmuxInspectResult.Error(message)
    }
    if (!hasSessionsMarker) {
        return RemoteTmuxInspectResult.Error(stderr.trim().ifBlank { "Unexpected tmux output" })
    }

    var section = TmuxSection.NONE
    val sessionsOrder = mutableListOf<Pair<String, Boolean>>()
    val windows = mutableListOf<RawTmuxWindow>()
    val panes = mutableListOf<RemoteTmuxPane>()

    for (line in lines) {
        when (line.trim()) {
            TMUX_SESSIONS -> { section = TmuxSection.SESSIONS; continue }
            TMUX_WINDOWS -> { section = TmuxSection.WINDOWS; continue }
            TMUX_PANES -> { section = TmuxSection.PANES; continue }
        }
        if (line.isBlank()) continue
        val cols = line.split('\t')
        when (section) {
            TmuxSection.SESSIONS -> if (cols.size >= 2) {
                sessionsOrder += cols[0] to ((cols[1].toIntOrNull() ?: 0) > 0)
            }
            TmuxSection.WINDOWS -> if (cols.size >= 6) {
                val winIdx = cols[1].toIntOrNull() ?: continue
                windows += RawTmuxWindow(
                    sessionName = cols[0],
                    index = winIdx,
                    name = cols[2],
                    active = cols[3] == "1",
                    bellFlag = cols[4] == "1",
                    activityFlag = cols[5] == "1",
                )
            }
            TmuxSection.PANES -> if (cols.size >= 7) {
                val winIdx = cols[1].toIntOrNull() ?: continue
                val paneIdx = cols[2].toIntOrNull() ?: continue
                panes += RemoteTmuxPane(
                    sessionName = cols[0],
                    windowIndex = winIdx,
                    paneIndex = paneIdx,
                    title = cols[3],
                    currentCommand = cols[4],
                    currentPath = cols[5],
                    active = cols[6] == "1",
                )
            }
            TmuxSection.NONE -> Unit
        }
    }

    val panesByWindow = panes.groupBy { it.sessionName to it.windowIndex }
    val windowsBySession = windows.groupBy { it.sessionName }
    val sessionInfos = sessionsOrder.map { (name, attached) ->
        RemoteTmuxSession(
            name = name,
            attached = attached,
            windows = windowsBySession[name].orEmpty()
                .sortedBy { it.index }
                .map { win ->
                    RemoteTmuxWindow(
                        sessionName = win.sessionName,
                        index = win.index,
                        name = win.name,
                        active = win.active,
                        bellFlag = win.bellFlag,
                        activityFlag = win.activityFlag,
                        panes = panesByWindow[win.sessionName to win.index].orEmpty().sortedBy { it.paneIndex },
                    )
                },
        )
    }.sortedByDescending { it.attached }

    return RemoteTmuxInspectResult.Available(sessionInfos)
}

fun remoteTmuxSelectWindowCmd(sessionName: String, windowIndex: Int): String =
    "tmux select-window -t ${posixQuote("$sessionName:$windowIndex")}"

fun remoteTmuxSelectPaneCmd(sessionName: String, windowIndex: Int, paneIndex: Int): String =
    "tmux select-pane -t ${posixQuote("$sessionName:$windowIndex.$paneIndex")}"

fun remoteTmuxNewWindowCmd(sessionName: String, windowName: String? = null): String {
    val target = posixQuote("$sessionName:")
    val cleanName = windowName?.trim()?.takeIf { it.isNotEmpty() }
    return if (cleanName != null) {
        "tmux new-window -t $target -n ${posixQuote(cleanName)}"
    } else {
        "tmux new-window -t $target"
    }
}

fun remoteTmuxKillWindowCmd(sessionName: String, windowIndex: Int): String =
    "tmux kill-window -t ${posixQuote("$sessionName:$windowIndex")}"

fun remoteTmuxNewSessionCmd(sessionName: String): String =
    "tmux new-session -d -s ${posixQuote(sessionName.trim())}"

fun remoteTmuxKillSessionCmd(sessionName: String): String =
    "tmux kill-session -t ${posixQuote("=$sessionName")}"

fun remoteTmuxSwitchClientCmd(sessionName: String, currentSessionName: String? = null): String {
    val target = posixQuote("=$sessionName")
    val clientLookup = if (currentSessionName != null) {
        val current = posixQuote("=${resolveTmuxSessionName(currentSessionName)}")
        "CLIENT=\$(tmux list-clients -t $current -F '#{client_tty}' 2>/dev/null | head -n 1); " +
            "if [ -z \"\$CLIENT\" ] && [ \"\$(tmux list-clients -F '#{client_tty}' 2>/dev/null | wc -l | tr -d ' ')\" = \"1\" ]; then " +
            "CLIENT=\$(tmux list-clients -F '#{client_tty}' 2>/dev/null | head -n 1); fi; "
    } else {
        "CLIENT=\$(tmux list-clients -F '#{client_tty}' 2>/dev/null | head -n 1); "
    }
    return "${clientLookup}if [ -n \"\$CLIENT\" ]; then tmux switch-client -c \"\$CLIENT\" -t $target; else exit 42; fi"
}

fun remoteTmuxAttachLine(sessionName: String): String =
    "tmux attach -t ${posixQuote("=$sessionName")}"

// ---- Git diff inspector -------------------------------------------------------------------------

data class RemoteGitChangedFile(
    val status: String,
    val path: String,
    val diffHunk: String,
)

data class RemoteGitRepoSnapshot(
    val repoRoot: String,
    val branch: String,
    val files: List<RemoteGitChangedFile>,
    val error: String? = null,
)

private const val GIT_ROOT = "__SHELLSURGE_GIT_ROOT__"
private const val GIT_BRANCH = "__SHELLSURGE_GIT_BRANCH__"
private const val GIT_STATUS = "__SHELLSURGE_GIT_STATUS__"
private const val GIT_DIFF = "__SHELLSURGE_GIT_DIFF__"
private const val GIT_ERR = "__SHELLSURGE_GIT_ERR__"

fun extractRemotePromptWorkingDir(tail: String): String? {
    val lines = tail.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeLast(8).reversed()
    val userHostDir = Regex("^[\\w.-]+@[\\w.-]+:(~(?:/[^\\s$#%>]*)?|/[^\\s$#%>]*)[$#%>]?.*$")
    val standaloneDir = Regex("^(~(?:/[^\\s()]+)*|/[^\\s()]+)\\s*(?:\\([^)]+\\))?\\s*[$#%>❯➜]?\\s*$")
    for (line in lines) {
        userHostDir.matchEntire(line)?.let { return it.groupValues[1] }
        standaloneDir.matchEntire(line)?.let { return it.groupValues[1] }
    }
    return null
}

fun remoteShellDirExpr(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed == "~") return "\"\$HOME\""
    if (trimmed.startsWith("~/")) return "\"\$HOME\"/" + posixQuote(trimmed.removePrefix("~/"))
    return posixQuote(trimmed)
}

fun buildRemoteGitSnapshotCommand(
    explicitDir: String?,
    promptDirHint: String?,
    tmuxSessionName: String? = null,
): String {
    val dirOverrideCmd = explicitDir?.takeIf { it.isNotBlank() }?.let { "DIR=${remoteShellDirExpr(it)}" } ?: ""
    val promptFallbackExpr = promptDirHint?.takeIf { it.isNotBlank() }?.let(::remoteShellDirExpr) ?: "\"\$HOME\""
    val exactTmuxTarget = posixQuote("=${resolveTmuxSessionName(tmuxSessionName)}")
    val script = """
        $dirOverrideCmd
        if [ -z "${'$'}DIR" ]; then
          DIR=${'$'}(tmux display-message -p -t $exactTmuxTarget '#{pane_current_path}' 2>/dev/null)
        fi
        if [ -z "${'$'}DIR" ]; then
          DIR=${'$'}(tmux display-message -p '#{pane_current_path}' 2>/dev/null)
        fi
        if [ -z "${'$'}DIR" ]; then
          DIR=$promptFallbackExpr
        fi
        cd "${'$'}DIR" 2>/dev/null || cd "${'$'}HOME"
        ROOT=${'$'}(git rev-parse --show-toplevel 2>/dev/null)
        if [ -z "${'$'}ROOT" ]; then
          echo "$GIT_ERR Not a git repository (${'$'}PWD)"
          exit 0
        fi
        cd "${'$'}ROOT" || exit 1
        echo "$GIT_ROOT"
        echo "${'$'}ROOT"
        echo "$GIT_BRANCH"
        git rev-parse --abbrev-ref HEAD 2>/dev/null || echo HEAD
        echo "$GIT_STATUS"
        git status --short 2>/dev/null
        echo "$GIT_DIFF"
        (git diff --no-color HEAD 2>/dev/null || git diff --no-color 2>/dev/null) | head -n 1500
    """.trimIndent()
    return "sh -c ${posixQuote(script)}"
}

fun buildRemoteResolveWorkingDirCommand(
    promptDirHint: String?,
    tmuxSessionName: String? = null,
): String {
    val promptExpr = promptDirHint?.takeIf { it.isNotBlank() }?.let(::remoteShellDirExpr) ?: "\"\$HOME\""
    val exactTmuxTarget = posixQuote("=${resolveTmuxSessionName(tmuxSessionName)}")
    val script = """
        DIR=${'$'}(tmux display-message -p -t $exactTmuxTarget '#{pane_current_path}' 2>/dev/null)
        if [ -z "${'$'}DIR" ]; then
          DIR=${'$'}(tmux display-message -p '#{pane_current_path}' 2>/dev/null)
        fi
        if [ -z "${'$'}DIR" ]; then
          DIR=$promptExpr
        fi
        echo "${'$'}DIR"
    """.trimIndent()
    return "sh -c ${posixQuote(script)}"
}

fun parseRemoteGitSnapshot(output: String): RemoteGitRepoSnapshot {
    val errLine = output.lines().firstOrNull { it.startsWith(GIT_ERR) }
    if (errLine != null) {
        return RemoteGitRepoSnapshot(
            repoRoot = "",
            branch = "",
            files = emptyList(),
            error = errLine.removePrefix(GIT_ERR).trim().ifEmpty { "Not a git repository." },
        )
    }

    var section = ""
    val rootLines = mutableListOf<String>()
    val branchLines = mutableListOf<String>()
    val statusLines = mutableListOf<String>()
    val diffLines = mutableListOf<String>()

    for (line in output.lines()) {
        when (line.trim()) {
            GIT_ROOT -> { section = GIT_ROOT; continue }
            GIT_BRANCH -> { section = GIT_BRANCH; continue }
            GIT_STATUS -> { section = GIT_STATUS; continue }
            GIT_DIFF -> { section = GIT_DIFF; continue }
        }
        when (section) {
            GIT_ROOT -> if (line.isNotBlank()) rootLines += line.trim()
            GIT_BRANCH -> if (line.isNotBlank()) branchLines += line.trim()
            GIT_STATUS -> if (line.isNotBlank()) statusLines += line
            GIT_DIFF -> diffLines += line
        }
    }

    val repoRoot = rootLines.firstOrNull().orEmpty()
    val branch = branchLines.firstOrNull().orEmpty()
    if (repoRoot.isBlank()) {
        return RemoteGitRepoSnapshot(
            repoRoot = "",
            branch = "",
            files = emptyList(),
            error = "Could not inspect git repository on remote host.",
        )
    }

    val diffByPath = mutableMapOf<String, String>()
    val currentBlock = StringBuilder()
    var currentPath: String? = null
    val diffHeaderRegex = Regex("^diff --git a/(.+?) b/(.+)$")

    fun flushDiff() {
        val path = currentPath ?: return
        val block = currentBlock.toString().trimEnd()
        if (block.isNotEmpty()) diffByPath[path] = block
    }

    for (line in diffLines) {
        val header = diffHeaderRegex.matchEntire(line)
        if (header != null) {
            flushDiff()
            currentBlock.clear()
            currentPath = header.groupValues[2]
            currentBlock.appendLine(line)
        } else if (currentPath != null) {
            currentBlock.appendLine(line)
        }
    }
    flushDiff()

    val files = statusLines.mapNotNull { raw ->
        if (raw.length < 4) return@mapNotNull null
        val code = raw.substring(0, 2).trim().ifEmpty { "M" }
        val rawPath = raw.substring(3).trim()
        val path = rawPath.substringAfter(" -> ").trim().removeSurrounding("\"")
        if (path.isEmpty()) return@mapNotNull null
        val hunk = diffByPath[path]
            ?: if (code == "??") "(untracked new file)" else "(no textual diff or binary change)"
        RemoteGitChangedFile(status = code, path = path, diffHunk = hunk)
    }

    return RemoteGitRepoSnapshot(repoRoot = repoRoot, branch = branch, files = files)
}
