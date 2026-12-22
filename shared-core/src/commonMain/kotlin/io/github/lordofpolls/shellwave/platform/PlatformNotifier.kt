package io.github.lordofpolls.shellwave.platform

/**
 * Session notifications (contracts/platform-interfaces.md §5, T041): background
 * completion/approval alerts for terminal sessions. On Android this is the simple
 * channel-backed path; the rich interactive notifications (inline answers, replies)
 * remain Android's `SessionAlerts` service, which also satisfies this contract's
 * intent on that platform. On Linux these map to desktop notifications, suppressed
 * while the app window is focused.
 */
interface PlatformNotifier {
    fun notifySessionAlert(sessionId: Long, title: String, body: String, hostId: Long?)

    fun notifyAgentState(sessionId: Long, title: String, body: String)

    fun dismissForSession(sessionId: Long)
}
