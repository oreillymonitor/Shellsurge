package io.github.lordofpolls.shellwave.platform

import org.slf4j.LoggerFactory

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
) : PlatformNotifier {

    override fun notifySessionAlert(sessionId: Long, title: String, body: String, hostId: Long?) {
        notify(title, body)
    }

    override fun notifyAgentState(sessionId: Long, title: String, body: String) {
        notify(title, body)
    }

    override fun dismissForSession(sessionId: Long) = Unit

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
