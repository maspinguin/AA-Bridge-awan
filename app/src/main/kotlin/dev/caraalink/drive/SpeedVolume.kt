package dev.caraalink.drive

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import dev.caraalink.settings.AppSettings

/**
 * Turns the music up a little at speed, where wind and road noise drown it out,
 * and back down when slower. A volume the owner sets mid-drive becomes the new
 * level it works from, and the drive ends at that level, not a boosted one.
 */
object SpeedVolume {

    /** One more step at each of these speeds, up to the setting's number of steps. */
    private val THRESHOLDS_KMH = intArrayOf(50, 80, 110)
    /** Drop a step only this far under its threshold, so hovering at 50 doesn't pump. */
    private const val HYSTERESIS_KMH = 10
    private const val MIN_CHANGE_MS = 4_000L

    private var base = -1
    private var applied = -1
    private var boost = 0
    private var lastChange = 0L

    fun reset() {
        base = -1
        applied = -1
        boost = 0
        lastChange = 0L
    }

    /**
     * Called every GPS fix, so it asks the audio service (an IPC) only when the
     * step actually changes, not every second; an owner's own volume change is
     * picked up then too.
     */
    fun onSpeed(ctx: Context, kmh: Float) {
        val steps = AppSettings.speedVolumeSteps(ctx)
        if (steps == 0 && boost == 0) return
        var b = boost.coerceAtMost(steps)
        while (b < steps && kmh >= THRESHOLDS_KMH[b]) b++
        while (b > 0 && kmh < THRESHOLDS_KMH[b - 1] - HYSTERESIS_KMH) b--
        if (b == boost) return
        val at = SystemClock.elapsedRealtime()
        if (at - lastChange < MIN_CHANGE_MS) return
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // First change this drive, or the owner changed the volume since ours: theirs is the level to work from.
        if (applied < 0 || now != applied) base = (now - boost * step(audio)).coerceAtLeast(0)
        val target = (base + b * step(audio)).coerceAtMost(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        boost = b
        lastChange = at
        if (target != now) audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        applied = target
    }

    /** End of drive: back to the owner's level if the volume is still ours. */
    fun restore(ctx: Context) {
        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio != null && base >= 0 && boost > 0 && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == applied) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, base, 0)
        }
        reset()
    }

    /** About a fifteenth of the range a step, so phones with 30 or 150 volume levels change audibly too. */
    private fun step(audio: AudioManager) = (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 15).coerceAtLeast(1)
}
