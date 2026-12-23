package io.github.lordofpolls.shellwave.platform

import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Linux notifications via `notify-send` (libnotify) argv execution — no shell, so
 * titles/bodies can never be interpreted as commands (T041). Suppressed while the
 * app window is focused ([isWindowFocused], wired to the desktop window in Main),
 * per the contract. [runCommand] is injectable for tests; the default is time-boxed.
 *
 * [dismissForSession] is a deliberate no-op: `notify-send` hands display ownership to
 * the notification server and exposes no retraction handle. Documented rather than
 * faked — session alerts are short-lived status banners.
 */
class DesktopPlatformNotifier(
    private val isWindowFocused: () -> Boolean = { false },
    private val runCommand: (List<String>) -> Boolean = { args ->
        runCommandWithTimeout(*args.toTypedArray(), timeoutMs = 3_000L) != null
    },
    private val pathEnvProvider: () -> String? = { System.getenv("PATH") },
) : PlatformNotifier {

    override fun notifySessionAlert(sessionId: Long, title: String, body: String, hostId: Long?) {
        notify(title, body)
    }

    override fun notifyAgentState(sessionId: Long, title: String, body: String) {
        notify(title, body)
    }

    override fun dismissForSession(sessionId: Long) = Unit

    fun isNotifySendAvailable(): Boolean = findExecutable("notify-send") != null

    fun isSoundAvailable(): Boolean =
        findExecutable("canberra-gtk-play") != null || findExecutable("paplay") != null

    /**
     * Posts a desktop notification with optional GNOME critical urgency (`--urgency=critical`)
     * and optional freedesktop alert sound via `canberra-gtk-play` or `paplay`.
     */
    fun notifyDesktopRich(
        title: String,
        body: String,
        urgent: Boolean = false,
        bypassFocusCheck: Boolean = false,
        playSound: Boolean = false,
    ): Boolean {
        if (!bypassFocusCheck && isWindowFocused()) {
            logger.debug("suppressing notification while window focused: {}", title)
            return false
        }
        val argv = buildList {
            add("notify-send")
            add("--app-name=ShellSurge")
            if (urgent) add("--urgency=critical")
            add(title)
            add(body)
        }
        val posted = runCatching { runCommand(argv) }
            .onFailure { logger.debug("notify-send failed: {}", it.message) }
            .getOrDefault(false)
        if (playSound) {
            playAlertSoundAsync(urgent = urgent)
        }
        return posted
    }

    fun sendTestNotification(playSound: Boolean = false): Result<Unit> {
        if (!isNotifySendAvailable()) {
            return Result.failure(IllegalStateException("notify-send not found on PATH (install libnotify)"))
        }
        val ok = notifyDesktopRich(
            title = "ShellSurge test",
            body = "Desktop notifications are working.",
            urgent = false,
            bypassFocusCheck = true,
            playSound = playSound,
        )
        return if (ok) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("notify-send failed to deliver notification"))
        }
    }

    private fun playAlertSoundAsync(urgent: Boolean) {
        val canberra = findExecutable("canberra-gtk-play")
        val paplay = if (canberra == null) findExecutable("paplay") else null
        val soundId = if (urgent) "bell" else "complete"
        val args = when {
            canberra != null -> listOf(canberra.toString(), "-i", soundId)
            paplay != null -> listOf(paplay.toString(), "/usr/share/sounds/freedesktop/stereo/$soundId.oga")
            else -> return
        }
        Thread({
            runCatching {
                ProcessBuilder(args)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
            }.onFailure { logger.debug("alert sound failed: {}", it.message) }
        }, "shellsurge-alert-sound").apply {
            isDaemon = true
            start()
        }
    }

    private fun findExecutable(name: String): java.nio.file.Path? {
        val pathEnv = pathEnvProvider() ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue
            val base = Paths.get(dir)
            if (!base.isAbsolute) continue
            val candidate = base.resolve(name)
            if (Files.isExecutable(candidate) && !Files.isDirectory(candidate)) return candidate
        }
        return null
    }

    private fun notify(title: String, body: String) {
        if (isWindowFocused()) {
            logger.debug("suppressing notification while window focused: {}", title)
            return
        }
        runCatching {
            runCommand(listOf("notify-send", "--app-name=ShellSurge", title, body))
        }.onFailure { logger.debug("notify-send failed: {}", it.message) }
    }

    private companion object {
        val logger = LoggerFactory.getLogger("DesktopPlatformNotifier")
    }
}
