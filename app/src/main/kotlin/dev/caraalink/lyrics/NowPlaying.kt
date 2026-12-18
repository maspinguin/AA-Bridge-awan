package dev.caraalink.lyrics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.caraalink.aa.AaProtobuf
import kotlin.math.abs

/**
 * What's playing, as Android Auto itself tells the head unit on its media
 * playback channel: the song shown in Android Auto's own media card, whichever
 * app it's from. Needs no permission at all. Reading other apps' media sessions
 * needed Notification access, and Google's fraud protection blocks installing
 * a sideloaded app that asks for it.
 *
 * Android Auto sends the position in whole seconds, about once a second. A
 * steady clock between those makes lines change on time; only a jump of more
 * than [REBASE_MS] (a seek) moves it. State lives on the main thread.
 */
object NowPlaying {

    data class Song(val title: String, val artist: String, val album: String?, val durationMs: Long)

    /** MediaPlaybackStatus.State, aasdk's MediaPlaybackStatusMessage.proto. */
    private const val STATE_PLAYING = 2L
    private const val REBASE_MS = 1_500L

    private val handler = Handler(Looper.getMainLooper())

    var song: Song? = null
        private set
    var playing = false
        private set
    private var baseMs = 0L
    private var baseAt = 0L

    /** Told on the main thread whenever the song, play/pause or a seek changes things. */
    var listener: (() -> Unit)? = null

    /** Where the song is now, in ms. */
    fun positionMs(): Long = if (playing) baseMs + (SystemClock.elapsedRealtime() - baseAt) else baseMs

    /** MediaPlaybackStatus{state=1, media_source=2, playback_seconds=3, ...}; called on the AA receive thread. */
    fun onStatus(body: ByteArray) {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return
        val isPlaying = fields.firstOrNull { it.number == 1 }?.varint == STATE_PLAYING
        val seconds = fields.firstOrNull { it.number == 3 }?.varint ?: return
        handler.post {
            // The reported second has already begun: its middle is the best guess.
            val reported = seconds * 1000 + 500
            val stateChanged = isPlaying != playing
            if (!stateChanged && abs(positionMs() - reported) <= REBASE_MS) return@post
            baseMs = reported
            baseAt = SystemClock.elapsedRealtime()
            playing = isPlaying
            listener?.invoke()
        }
    }

    /** MediaPlaybackMetadata{song=1, artist=2, album=3, album_art=4, playlist=5, duration_seconds=6}. */
    fun onMetadata(body: ByteArray) {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return
        fun text(n: Int) = fields.firstOrNull { it.number == n }?.bytes?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
        val title = text(1)
        val artist = text(2)
        val next = if (title == null || artist == null) null else Song(
            title = title,
            artist = artist,
            album = text(3),
            durationMs = (fields.firstOrNull { it.number == 6 }?.varint ?: 0L) * 1000,
        )
        handler.post {
            if (next == song) return@post
            song = next
            listener?.invoke()
        }
    }

    /** Android Auto disconnected: nothing is known to be playing any more. */
    fun clear() = handler.post {
        song = null
        playing = false
        baseMs = 0L
        listener?.invoke()
    }
}
