package dev.caraalink.lyrics

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.preference.PreferenceManager
import dev.caraalink.aa.NightMode
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.drive.DriveMonitor
import dev.caraalink.settings.AppSettings

/**
 * The line of the song playing now, on a strip over Android Auto on the car
 * screen. Follows Spotify's media session (any player when Spotify isn't the
 * one playing) and looks the lyrics up through [LyricsSource].
 *
 * Kept cheap on purpose: nothing polls. Each line schedules exactly one wake-up
 * for the moment the next line starts; a pause or seek reschedules from the
 * player's own position, so a new line costs one small layout of the strip
 * every few seconds. Everything runs on the main thread, and only while an
 * Android Auto screen is attached; how it looks is [LyricStrip].
 */
object CarLyrics {

    private const val SPOTIFY = "com.spotify.music"
    /** Never wake up sooner than this, even for lines a few ms apart. */
    private const val MIN_WAKE_MS = 20L

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var logger: DiagnosticLogger? = null
    private var view: LyricStrip? = null
    private var sessions: MediaSessionManager? = null
    private var controller: MediaController? = null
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

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> follow(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = onTrack(metadata)
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onSessionDestroyed() {
            val ctx = context ?: return
            runCatching { sessions?.getActiveSessions(NowPlayingListener.component(ctx)) }.getOrNull()?.let(::follow)
        }
    }

    /** Starts showing lyrics in [strip] if the owner turned them on. Call on the main thread. */
    fun attach(strip: LyricStrip) {
        detach()
        val ctx = strip.context.applicationContext
        if (!AppSettings.carLyrics(ctx)) return
        val log = logger ?: DiagnosticLogger(ctx, "lyrics").also { logger = it }
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return
        val component = NowPlayingListener.component(ctx)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, component, handler)
            context = ctx
            view = strip
            sessions = msm
            PreferenceManager.getDefaultSharedPreferences(ctx).registerOnSharedPreferenceChangeListener(looks)
            strip.applySettings()
            strip.setNight(NightMode.current(ctx) == true)
            follow(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            log.log("no notification access; lyrics off")
            runCatching { msm.removeOnActiveSessionsChangedListener(sessionsChanged) }
            context = null
            view = null
            sessions = null
        }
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

    /**
     * Title and artist of what's playing, for "<wake word>, lagu apa ini?". Null when
     * nothing is; throws SecurityException without Notification access.
     */
    fun nowPlaying(context: Context): Pair<String, String?>? {
        val metadata = controller?.metadata ?: run {
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val list = msm.getActiveSessions(NowPlayingListener.component(context))
            (list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull())?.metadata
        }
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: return null
        return title to metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
    }

    /** A new connection: back to the owner's choice of shown or hidden at the start, whatever was said last drive. */
    fun newDrive(context: Context) {
        val startHidden = !AppSettings.carLyricsStartShown(context)
        handler.post { hidden = startHidden }
    }

    fun detach() {
        handler.removeCallbacks(tick)
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        context?.let { PreferenceManager.getDefaultSharedPreferences(it).unregisterOnSharedPreferenceChangeListener(looks) }
        controller?.unregisterCallback(callback)
        view?.karaoke = false
        view?.hide()
        sessions = null
        controller = null
        view = null
        context = null
        lyrics = null
        track = null
        shown = -2
    }

    /** Picks the player to follow: one that's playing, Spotify first; else whichever Android lists first. */
    private fun follow(list: List<MediaController>) {
        val playing = list.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val pick = playing.firstOrNull { it.packageName == SPOTIFY } ?: playing.firstOrNull()
            ?: list.firstOrNull { it.packageName == SPOTIFY } ?: list.firstOrNull()
        if (pick?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = pick
        pick?.registerCallback(callback, handler)
        onTrack(pick?.metadata)
    }

    private fun onTrack(metadata: MediaMetadata?) {
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val next = if (title.isNullOrBlank() || artist.isNullOrBlank()) null else LyricsSource.Track(
            title = title,
            artist = artist,
            album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
            durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
        )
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
        val l = lyrics
        val state = controller?.playbackState
        if (l == null || state == null) return show(-1, null)
        val playing = state.state == PlaybackState.STATE_PLAYING
        val speed = state.playbackSpeed.takeIf { it > 0f } ?: 1f
        val position = if (playing) {
            state.position + ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * speed).toLong()
        } else {
            state.position
        }
        val index = l.indexAt(position)
        show(index, l)
        if (!playing) return
        val nextAt = l.nextStartMs(index) ?: return
        handler.postDelayed(tick, ((nextAt - position) / speed).toLong().coerceAtLeast(MIN_WAKE_MS))
    }

    private fun show(index: Int, l: LrcLyrics?) {
        if (index == shown) return
        shown = index
        val strip = view ?: return
        val text = if (l != null && index >= 0) l.line(index) else ""
        if (text.isEmpty()) strip.hide() else strip.show(text, l?.lineOrNull(index + 1)?.takeIf { it.isNotEmpty() }, l?.lineOrNull(index - 1))
    }
}
