package com.lovetrack.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.lovetrack.app.MainActivity

object Notifications {
    const val CHANNEL_SERVICE = "location_sharing"
    const val CHANNEL_PARTNER = "partner_updates"
    const val CHANNEL_SOS = "sos_alerts"

    const val ID_SERVICE = 1001
    const val ID_PINGS = 2001
    const val ID_MESSAGES = 2002
    const val ID_BATTERY = 2003
    const val ID_SOS = 2004
    const val ID_WALK = 2005
    const val ID_NUDGE = 2006
    /** Meet-up arrival alerts use IDs from this base upwards. */
    const val ID_MEETUP_BASE = 4000
    /** Place alerts use IDs from this base upwards so several can show at once. */
    const val ID_PLACES_BASE = 3000

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "Sharing status", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PARTNER, "Partner updates", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SOS, "SOS alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }

    fun openAppIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun show(
        ctx: Context,
        id: Int,
        title: String,
        text: String,
        channel: String = CHANNEL_PARTNER,
        urgent: Boolean = false,
    ) {
        val manager = NotificationManagerCompat.from(ctx)
        if (!manager.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(if (urgent) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(ctx))
            .build()
        try {
            manager.notify(id, notification)
        } catch (e: SecurityException) {
            // Notification permission not granted on Android 13+.
        }
    }
}
