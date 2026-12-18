package dev.caraalink.drive

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.caraalink.R

/** Phone notifications for the drive features: where the car was parked, and the rest reminder without TTS. */
object DriveNotices {

    private const val CHANNEL_ID = "drive"
    const val ID_PARKED = 4101
    const val ID_REST = 4102

    fun post(context: Context, id: Int, title: String, text: String, tap: PendingIntent? = null) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.drive_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        // Without the notification permission this is simply dropped.
        runCatching { manager.notify(id, notification) }
    }
}
