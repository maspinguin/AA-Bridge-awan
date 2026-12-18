package dev.caraalink.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.SystemClock
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import java.util.Locale

/** When the car disconnects, a notification that opens the spot it was left at in the maps app. */
object ParkingSpot {

    /** An older fix, or a vaguer one, could be the wrong floor or the wrong street. */
    private const val MAX_AGE_MS = 5 * 60_000L
    private const val MAX_ACCURACY_M = 100f

    fun save(ctx: Context, fix: Location?) {
        if (!AppSettings.parkingSpot(ctx) || fix == null) return
        val ageMs = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000
        if (ageMs > MAX_AGE_MS || (fix.hasAccuracy() && fix.accuracy > MAX_ACCURACY_M)) return
        val label = Uri.encode(ctx.getString(R.string.parking_pin))
        val geo = String.format(Locale.US, "geo:0,0?q=%.6f,%.6f(%s)", fix.latitude, fix.longitude, label)
        val tap = PendingIntent.getActivity(
            ctx, 0, Intent(Intent.ACTION_VIEW, Uri.parse(geo)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        DriveNotices.post(ctx, DriveNotices.ID_PARKED, ctx.getString(R.string.parking_title), ctx.getString(R.string.parking_text), tap)
    }
}
