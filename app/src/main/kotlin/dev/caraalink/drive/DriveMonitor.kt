package dev.caraalink.drive

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.preference.PreferenceManager
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.lyrics.CarLyrics
import dev.caraalink.settings.AppSettings

/**
 * Speed and moving/parked from the phone's GPS for one drive (one car
 * connection), feeding the speedometer, speed-based volume, rest reminder,
 * parking spot and karaoke's parked-only rule. CarbitLink sends no speed,
 * gear or handbrake to the phone, so GPS is all there is.
 *
 * Listens only while one of those is on, at one fix a second. The GPS itself is
 * already on for the whole connection anyway (CarFeatures answers the head
 * unit's own location queries), so this adds a callback a second, not a GPS.
 * Everything runs on the main thread.
 */
object DriveMonitor {

    private const val UPDATE_MS = 1_000L
    /** No fix for this long: the speed is unknown (tunnel, basement). */
    private const val STALE_MS = 5_000L
    private const val MOVING_KMH = 8f
    private const val STOPPED_KMH = 2f
    /** Two fixes in a row over [MOVING_KMH]: one alone can be GPS jitter while standing still. */
    private const val MOVING_FIXES = 2
    /** Stopped this long counts as parked; shorter is traffic. */
    private const val PARKED_AFTER_MS = 10_000L
    /** Auto-resume waits for the car's Bluetooth and Android Auto to settle first. */
    private const val RESUME_DELAY_MS = 6_000L

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var logger: DiagnosticLogger? = null
    private var gpsOn = false
    private var movingFixes = 0
    private var stoppedSince = 0L

    /** Km/h from the latest fix, null when there's none recent. */
    var speedKmh: Float? = null
        private set
    var lastFix: Location? = null
        private set
    var moving = false
        private set
    /** Stopped for [PARKED_AFTER_MS]; false again as soon as the car moves. */
    var parked = false
        private set

    var speedometer: SpeedometerView? = null
        set(value) {
            field = value
            value?.setSpeed(speedKmh)
        }

    private val listener = LocationListener { onFix(it) }

    /** A drive setting turned on mid-drive starts listening at once. */
    private val settings = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in DRIVE_KEYS) context?.let(::refresh)
    }
    private val DRIVE_KEYS = setOf("speedometer", "speed_volume", "rest_reminder_minutes", "parking_spot", "car_lyrics_karaoke")

    private val stale = Runnable {
        speedKmh = null
        speedometer?.setSpeed(null)
    }

    private val resume = Runnable {
        val ctx = context ?: return@Runnable
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return@Runnable
        if (!AppSettings.autoResumeMusic(ctx) || audio.isMusicActive) return@Runnable
        logger?.log("resuming music")
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
    }

    /** A car connected. Safe to call again. */
    fun start(context: Context) = handler.post {
        if (this.context != null) return@post
        val app = context.applicationContext
        this.context = app
        logger = logger ?: DiagnosticLogger(app, "drive")
        speedKmh = null
        lastFix = null
        moving = false
        parked = false
        movingFixes = 0
        stoppedSince = 0L
        RestReminder.reset()
        SpeedVolume.reset()
        handler.postDelayed(resume, RESUME_DELAY_MS)
        PreferenceManager.getDefaultSharedPreferences(app).registerOnSharedPreferenceChangeListener(settings)
        refresh(app)
    }

    /** The car disconnected: remembers where it was left, puts the volume back. */
    fun stop() = handler.post {
        val ctx = context ?: return@post
        handler.removeCallbacks(resume)
        handler.removeCallbacks(stale)
        PreferenceManager.getDefaultSharedPreferences(ctx).unregisterOnSharedPreferenceChangeListener(settings)
        stopGps(ctx)
        ParkingSpot.save(ctx, lastFix)
        SpeedVolume.restore(ctx)
        RestReminder.reset()
        context = null
    }

    /** Listens to GPS while a setting needs it, and stops once none does. */
    fun refresh(context: Context) {
        val ctx = this.context ?: return
        if (!needsGps(context)) return stopGps(ctx)
        if (gpsOn) return
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            logger?.log("no precise location permission; no speed")
            return
        }
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        try {
            // Only GPS reports speed; network locations don't.
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_MS, 0f, listener, Looper.getMainLooper())
            gpsOn = true
            logger?.log("GPS on")
        } catch (e: Exception) {
            logger?.log("GPS unavailable: $e")
        }
    }

    private fun stopGps(ctx: Context) {
        if (!gpsOn) return
        runCatching { ctx.getSystemService(LocationManager::class.java)?.removeUpdates(listener) }
        gpsOn = false
    }

    private fun needsGps(ctx: Context) =
        AppSettings.speedometer(ctx) || AppSettings.speedVolumeSteps(ctx) > 0 || AppSettings.restReminderMinutes(ctx) > 0 ||
            AppSettings.parkingSpot(ctx) || AppSettings.karaoke(ctx)

    /**
     * Whether parked-only things (karaoke) may show: parked, or no speed at all
     * (basement, tunnel) after the last known state wasn't moving.
     */
    fun mayShowParked(): Boolean = parked || (speedKmh == null && !moving)

    private fun onFix(loc: Location) {
        val ctx = context ?: return
        lastFix = loc
        handler.removeCallbacks(stale)
        handler.postDelayed(stale, STALE_MS)
        val kmh = if (loc.hasSpeed()) loc.speed * 3.6f else null
        speedKmh = kmh
        speedometer?.setSpeed(kmh)
        if (kmh == null) return
        val now = SystemClock.elapsedRealtime()
        if (kmh >= MOVING_KMH) {
            stoppedSince = 0L
            if (++movingFixes >= MOVING_FIXES && !moving) {
                moving = true
                parked = false
                CarLyrics.onMoving()
            }
        } else {
            movingFixes = 0
            if (kmh <= STOPPED_KMH) {
                if (stoppedSince == 0L) stoppedSince = now
                moving = false
                if (!parked && now - stoppedSince >= PARKED_AFTER_MS) parked = true
            }
        }
        SpeedVolume.onSpeed(ctx, kmh)
        RestReminder.onFix(ctx, now, moving)
    }
}
