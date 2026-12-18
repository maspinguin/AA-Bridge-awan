package dev.caraalink.lyrics

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import dev.caraalink.aa.NightMode
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.drive.DriveMonitor
import dev.caraalink.settings.AppSettings

/**
 * The line of the song playing now, on a strip over Android Auto on the car
 * screen. Follows the song Android Auto shows ([NowPlaying], Spotify or any
 * other player, no permission needed) and looks the lyrics up through [LyricsSource].
 *
 * Kept cheap on purpose: nothing polls. Each line schedules exactly one wake-up
 * for the moment the next line starts; a pause or seek reschedules from
 * Android Auto's position, so a new line costs one small layout of the strip
 * every few seconds. Everything runs on the main thread, and only while an
 * Android Auto screen is attached; how it looks is [LyricStrip].
 */
object CarLyrics {

    /** Never wake up sooner than this, even for lines a few ms apart. */
    private const val MIN_WAKE_MS = 20L

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var logger: DiagnosticLogger? = null
    private var view: LyricStrip? = null
    private var lyrics: LrcLyrics? = null
    /** Read on the lookup thread to skip songs already skipped. */
    @Volatile
    private var track: LyricsSource.Track? = null
    /** The line on screen: -1 none yet, -2 nothing drawn since attach. */
    private var shown = -2
    /** Hidden by voice ("<wake word>, sembunyikan lirik") until said otherwise or the next drive. */
    private var hidden = false

    enum class Karaoke { ON, OFF, NOT_PARKED, DISABLED }

    private val tick = Runnable { update() }

    /** Settings changed while the car screen is up: restyle the strip now, no reconnect. */
    private val looks = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || !key.startsWith("car_lyrics_") || key == "car_lyrics_start_shown") return@OnSharedPreferenceChangeListener
        view?.applySettings()
        shown = -2
        update()
    }

    /** Starts showing lyrics in [strip] if the owner turned them on. Call on the main thread. */
    fun attach(strip: LyricStrip) {
        detach()
        val ctx = strip.context.applicationContext
        if (!AppSettings.carLyrics(ctx)) return
        logger = logger ?: DiagnosticLogger(ctx, "lyrics")
        context = ctx
        view = strip
        PreferenceManager.getDefaultSharedPreferences(ctx).registerOnSharedPreferenceChangeListener(looks)
        strip.applySettings()
        strip.setNight(NightMode.current(ctx) == true)
        NowPlaying.listener = ::onNowPlaying
        onNowPlaying()
    }

    /**
     * Hides or shows the strip at once, no reconnect, for this drive only. Lyrics keep
     * being looked up meanwhile, so showing them again is instant. False when lyrics
     * are off in Settings. Call on the main thread.
     */
    fun setHidden(context: Context, hide: Boolean): Boolean {
        if (!AppSettings.carLyrics(context)) return false
        hidden = hide
        if (hide) view?.karaoke = false
        shown = -2
        update()
        return true
    }

    /**
     * The voice version of Settings' "show lyrics when a drive starts": saves it,
     * and shows or hides the strip now too. False when lyrics are off in Settings.
     */
    fun setStartShown(context: Context, shown: Boolean): Boolean {
        if (!AppSettings.carLyrics(context)) return false
        AppSettings.setCarLyricsStartShown(context, shown)
        return setHidden(context, !shown)
    }

    /**
     * Karaoke: the lyrics large over the whole car screen, only while parked
     * (see [DriveMonitor.mayShowParked]); moving ends it, see [onMoving].
     */
    fun setKaraoke(context: Context, on: Boolean): Karaoke {
        val strip = view
        if (!AppSettings.carLyrics(context) || !AppSettings.karaoke(context) || strip == null) return Karaoke.DISABLED
        if (on && !DriveMonitor.mayShowParked()) return Karaoke.NOT_PARKED
        if (on) hidden = false
        strip.karaoke = on
        shown = -2
        update()
        return if (on) Karaoke.ON else Karaoke.OFF
    }

    /** The car started moving: nothing parked-only stays on screen. */
    fun onMoving() {
        val strip = view ?: return
        if (!strip.karaoke) return
        logger?.log("moving; karaoke off")
        strip.karaoke = false
        shown = -2
        update()
    }

    /** Title and artist of what Android Auto is playing, for "<wake word>, lagu apa ini?"; null when nothing is. */
    fun nowPlaying(): Pair<String, String>? = NowPlaying.song?.let { it.title to it.artist }

    /** A new connection: back to the owner's choice of shown or hidden at the start, whatever was said last drive. */
    fun newDrive(context: Context) {
        val startHidden = !AppSettings.carLyricsStartShown(context)
        handler.post { hidden = startHidden }
    }

    fun detach() {
        handler.removeCallbacks(tick)
        NowPlaying.listener = null
        context?.let { PreferenceManager.getDefaultSharedPreferences(it).unregisterOnSharedPreferenceChangeListener(looks) }
        view?.karaoke = false
        view?.hide()
        view = null
        context = null
        lyrics = null
        track = null
        shown = -2
    }

    /** The song, play/pause or position changed in Android Auto. */
    private fun onNowPlaying() {
        val song = NowPlaying.song
        val next = song?.let { LyricsSource.Track(it.title, it.artist, it.album, it.durationMs) }
        if (next == track) return update()
        track = next
        lyrics = null
        // Day turns to night over a drive; a new song is a cheap enough moment to check.
        context?.let { ctx -> view?.setNight(NightMode.current(ctx) == true) }
        update()
        if (next == null) return
        LyricsSource.fetch(next, stillWanted = { track == next }) { found ->
            handler.post {
                if (track != next) return@post
                lyrics = found
                logger?.log(if (found != null) "lyrics found" else "no synced lyrics for this song")
                update()
            }
        }
    }

    /** Shows the line for the player's position now and schedules the next change. */
    private fun update() {
        handler.removeCallbacks(tick)
        if (hidden) {
            view?.hide()
            return
        }
        val l = lyrics ?: return show(-1, null)
        val position = NowPlaying.positionMs()
        val index = l.indexAt(position)
        show(index, l)
        if (!NowPlaying.playing) return
        val nextAt = l.nextStartMs(index) ?: return
        handler.postDelayed(tick, (nextAt - position).coerceAtLeast(MIN_WAKE_MS))
    }

    private fun show(index: Int, l: LrcLyrics?) {
        if (index == shown) return
        shown = index
        val strip = view ?: return
        val text = if (l != null && index >= 0) l.line(index) else ""
        if (text.isEmpty()) strip.hide() else strip.show(text, l?.lineOrNull(index + 1)?.takeIf { it.isNotEmpty() }, l?.lineOrNull(index - 1))
    }
}
