package dev.caraalink.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Looks up time-synced lyrics on LRCLIB (lrclib.net, free, no key), once per
 * track: answers, including "none", are kept for the drive. Spotify has its own
 * lyrics but no API for other apps, so the track Spotify reports goes here.
 *
 * One low-priority thread does every lookup, so skipping through songs queues
 * them instead of opening many connections, and none of it touches the video,
 * audio or main threads.
 */
object LyricsSource {

    data class Track(val title: String, val artist: String, val album: String?, val durationMs: Long)

    private const val BASE = "https://lrclib.net/api"
    private const val TIMEOUT_MS = 5_000
    private const val CACHE_SIZE = 32
    /** LRCLIB's durations and the player's can differ a little for the same recording. */
    private const val DURATION_SLACK_S = 3
    private const val USER_AGENT = "Halo-Awan (https://github.com/maspinguin/AA-Bridge-awan)"
    private val TITLE_EXTRAS = Regex("""\s*[(\[](feat|ft|with)\.?\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LyricsSource").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    /** Touched on [io] only. A null value means the track has no synced lyrics. */
    private val cache = object : LinkedHashMap<Track, LrcLyrics?>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Track, LrcLyrics?>?) = size > CACHE_SIZE
    }

    /**
     * Calls [done] on a background thread with the lyrics, or null when there are none.
     * Skipped entirely once [stillWanted] says the song already changed.
     */
    fun fetch(track: Track, stillWanted: () -> Boolean, done: (LrcLyrics?) -> Unit) = io.execute {
        if (cache.containsKey(track)) {
            done(cache[track])
            return@execute
        }
        if (!stillWanted()) return@execute
        val lyrics = try {
            lookup(track)?.let(LrcLyrics::parse)?.takeUnless { it.isEmpty }
        } catch (e: IOException) {
            // Offline or LRCLIB down: not cached, so the next play of this song tries again.
            done(null)
            return@execute
        }
        cache[track] = lyrics
        done(lyrics)
    }

    private fun lookup(track: Track): String? {
        val exact = buildString {
            append("$BASE/get?track_name=").append(enc(track.title))
            append("&artist_name=").append(enc(track.artist))
            track.album?.let { append("&album_name=").append(enc(it)) }
            if (track.durationMs > 0) append("&duration=").append(track.durationMs / 1000)
        }
        get(exact)?.let { synced(JSONObject(it)) }?.let { return it }
        // Players often add " - Remastered 2011" or "(feat. ...)" that LRCLIB's own titles leave out.
        val title = track.title.substringBefore(" - ").replace(TITLE_EXTRAS, "").trim().ifEmpty { track.title }
        val results = get("$BASE/search?track_name=${enc(title)}&artist_name=${enc(track.artist)}")?.let(::JSONArray) ?: return null
        val seconds = track.durationMs / 1000
        var fallback: String? = null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val lrc = synced(item) ?: continue
            if (seconds <= 0 || abs(item.optDouble("duration", 0.0) - seconds) <= DURATION_SLACK_S) return lrc
            if (fallback == null) fallback = lrc
        }
        return fallback
    }

    private fun synced(item: JSONObject): String? =
        if (item.isNull("syncedLyrics")) null else item.optString("syncedLyrics").takeIf { it.isNotBlank() }

    /** The body of a 200 answer, null for 404; anything else is an [IOException]. */
    private fun get(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            return when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> conn.inputStream.bufferedReader().use { it.readText() }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
