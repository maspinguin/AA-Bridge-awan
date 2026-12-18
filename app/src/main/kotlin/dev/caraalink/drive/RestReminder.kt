package dev.caraalink.drive

import android.content.Context
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.voice.VoiceCommands
import dev.caraalink.voice.VoiceLanguage

/**
 * After the chosen time behind the wheel, suggests a break out loud (or as a
 * notification when spoken replies aren't available), then again every
 * [REPEAT_MS]. Short stops in traffic keep counting; a stop of [REST_MS]
 * counts as the break and starts over.
 */
object RestReminder {

    private const val REST_MS = 10 * 60_000L
    private const val REPEAT_MS = 30 * 60_000L

    private var drivingSince = 0L
    private var stoppedSince = 0L
    private var remindedAt = 0L

    fun reset() {
        drivingSince = 0L
        stoppedSince = 0L
        remindedAt = 0L
    }

    fun onFix(ctx: Context, now: Long, moving: Boolean) {
        val minutes = AppSettings.restReminderMinutes(ctx)
        if (minutes <= 0) return
        if (!moving) {
            if (stoppedSince == 0L) stoppedSince = now
            if (now - stoppedSince >= REST_MS) reset()
            return
        }
        stoppedSince = 0L
        if (drivingSince == 0L) drivingSince = now
        val due = if (remindedAt == 0L) drivingSince + minutes * 60_000L else remindedAt + REPEAT_MS
        if (now < due) return
        remindedAt = now
        val driven = ((now - drivingSince) / 60_000L).toInt()
        val spoken = VoiceCommands.announce { language -> text(language, driven) }
        if (!spoken) DriveNotices.post(ctx, DriveNotices.ID_REST, ctx.getString(R.string.rest_title), text(VoiceLanguage.ID.takeIf { isIndonesian(ctx) } ?: VoiceLanguage.EN, driven))
    }

    private fun isIndonesian(ctx: Context) = ctx.resources.configuration.locales[0].language in setOf("in", "id")

    private fun text(language: VoiceLanguage, minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when (language) {
            VoiceLanguage.ID -> {
                val time = listOfNotNull(h.takeIf { it > 0 }?.let { "$it jam" }, m.takeIf { it > 0 }?.let { "$it menit" }).joinToString(" ")
                "Sudah $time menyetir. Istirahat sebentar, yuk."
            }
            VoiceLanguage.EN -> {
                val time = listOfNotNull(
                    h.takeIf { it > 0 }?.let { if (it == 1) "1 hour" else "$it hours" },
                    m.takeIf { it > 0 }?.let { "$it minutes" },
                ).joinToString(" ")
                "You've been driving for $time. Time for a short break."
            }
        }
    }
}
