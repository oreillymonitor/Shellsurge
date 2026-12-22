package io.github.lordofpolls.shellwave.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Simple Android [PlatformNotifier] (T041): posts to the same `session_alerts` channel
 * the rich `SessionAlerts` service uses (created idempotently; that service remains the
 * primary, action-rich notifier on Android — this implementation serves shared-core
 * callers that only have the contract). Notification ids are derived from the session id
 * so [dismissForSession] cancels exactly what these calls posted.
 */
class AndroidPlatformNotifier(context: Context) : PlatformNotifier {

    private val appContext: Context = context.applicationContext
    private val manager: NotificationManagerCompat =
        NotificationManagerCompat.from(appContext.applicationContext)

    override fun notifySessionAlert(sessionId: Long, title: String, body: String, hostId: Long?) {
        notify(sessionId, title, body)
    }

    override fun notifyAgentState(sessionId: Long, title: String, body: String) {
        notify(sessionId, title, body)
    }

    override fun dismissForSession(sessionId: Long) {
        manager.cancel(notificationId(sessionId))
    }

    private fun notify(sessionId: Long, title: String, body: String) {
        ensureChannel()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(notificationId(sessionId), notification) }
    }

    private fun ensureChannel() {
        val system = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (system.getNotificationChannel(CHANNEL_ID) == null) {
            system.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Session alerts", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun notificationId(sessionId: Long): Int =
        NOTIFICATION_ID_BASE + (sessionId and 0x3FFFFFFF).toInt()

    private companion object {
        const val CHANNEL_ID = "session_alerts"
        const val NOTIFICATION_ID_BASE = 70_000
    }
}
