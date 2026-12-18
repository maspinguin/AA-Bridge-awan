package dev.caraalink.lyrics

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Exists only so Android lets [CarLyrics] see which song is playing: reading
 * other apps' media sessions needs Notification access. The access holds while
 * unbound, so it unbinds at once and never receives the phone's notifications.
 */
class NowPlayingListener : NotificationListenerService() {

    override fun onListenerConnected() {
        requestUnbind()
    }

    companion object {
        fun component(context: Context) = ComponentName(context, NowPlayingListener::class.java)

        fun granted(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
}
