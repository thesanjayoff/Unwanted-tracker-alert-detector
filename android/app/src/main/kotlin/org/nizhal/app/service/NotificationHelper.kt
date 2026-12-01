package org.nizhal.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import org.nizhal.app.BuildConfig
import org.nizhal.app.data.SettingsStore
import org.nizhal.detection.AlertLevel

/**
 * Builds the persistent scanning notification and alert notifications.
 *
 * Discreet mode (product rule): when enabled, every notification uses a
 * neutral title/text and is marked VISIBILITY_PRIVATE with a generic
 * public version, so a lock screen glance -- which someone else might be
 * watching -- never reveals that this is a tracker-detection app.
 */
object NotificationHelper {
    const val CHANNEL_SCANNING = "scanning_status"
    const val CHANNEL_ALERTS_NOTE = "alerts_note"
    const val CHANNEL_ALERTS_WARNING = "alerts_warning"
    const val CHANNEL_ALERTS_URGENT = "alerts_urgent"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SCANNING, "Scanning status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The persistent notification shown while scanning for trackers."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS_NOTE, "Tracker notes", NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS_WARNING, "Tracker warnings", NotificationManager.IMPORTANCE_HIGH),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS_URGENT, "Urgent tracker alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            },
        )
    }

    fun scanningNotification(context: Context, settings: SettingsStore, statusText: String): android.app.Notification {
        val discreet = settings.discreetModeEnabled
        val title = if (discreet) "Device utility running" else "${BuildConfig.APP_NAME} is watching for trackers"
        val text = if (discreet) "Background service active" else statusText

        return baseBuilder(context, CHANNEL_SCANNING, discreet)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun alertNotification(
        context: Context,
        settings: SettingsStore,
        level: AlertLevel,
        identitySummary: String,
        explanation: String,
        notificationId: Int,
    ): Pair<Int, android.app.Notification> {
        val discreet = settings.discreetModeEnabled
        val channel = when (level) {
            AlertLevel.NOTE -> CHANNEL_ALERTS_NOTE
            AlertLevel.WARNING -> CHANNEL_ALERTS_WARNING
            AlertLevel.URGENT -> CHANNEL_ALERTS_URGENT
            AlertLevel.NONE -> CHANNEL_ALERTS_NOTE
        }
        val title = if (discreet) "Device utility" else realTitleFor(level)
        val text = if (discreet) "Open the app for details" else "$identitySummary: $explanation"

        val notification = baseBuilder(context, channel, discreet)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(priorityFor(level))
            .setAutoCancel(false) // product rule: never silently suppress a high-confidence alert
            .build()
        return notificationId to notification
    }

    private fun realTitleFor(level: AlertLevel): String = when (level) {
        AlertLevel.NOTE -> "A tracker has been nearby several times"
        AlertLevel.WARNING -> "Possible tracker travelling with you"
        AlertLevel.URGENT -> "Likely tracker travelling with you"
        AlertLevel.NONE -> "Tracker update"
    }

    private fun priorityFor(level: AlertLevel): Int = when (level) {
        AlertLevel.NOTE -> NotificationCompat.PRIORITY_DEFAULT
        AlertLevel.WARNING -> NotificationCompat.PRIORITY_HIGH
        AlertLevel.URGENT -> NotificationCompat.PRIORITY_MAX
        AlertLevel.NONE -> NotificationCompat.PRIORITY_DEFAULT
    }

    private fun baseBuilder(context: Context, channel: String, discreet: Boolean): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_notify_sync) // TODO: replace with a custom monochrome icon
        if (discreet) {
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat.Builder(context, channel)
                        .setSmallIcon(android.R.drawable.stat_notify_sync)
                        .setContentTitle("Device utility")
                        .setContentText("Open the app for details")
                        .build(),
                )
        }
        return builder
    }
}
