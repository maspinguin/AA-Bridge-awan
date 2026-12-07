package dev.caraalink.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings

/**
 * Lowers the music while the driver talks to Google Assistant. With the phone
 * playing music itself ("phone plays music" route), Android Auto leaves ducking
 * to the car, which here never hears the music. So the music stayed loud over
 * the driver's own words at the phone's mic.
 *
 * Holds a may-duck audio focus only while Android Auto's mic is open. Holding it
 * through the answer made Assistant itself the focus loser whenever it already
 * had focus when the mic opened, so Assistant's reply came out quiet -- on the
 * first turn of every hold, until the 30 s cap let go. Assistant takes focus for
 * its own answer, which lowers the music then.
 * Everything runs on the main thread.
 */
object AssistantDucking {

    /** The music always comes back up after this, whatever happened. */
    private const val MAX_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var audio: AudioManager? = null
    private var logger: DiagnosticLogger? = null
    private var focus: AudioFocusRequest? = null

    private val cap = Runnable { release("time limit") }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Android Auto opened (true) or closed its mic. */
    fun setAaMicOpen(context: Context, open: Boolean) {
        val app = context.applicationContext
        handler.post { if (open) duck(app) else release("mic closed") }
    }

    private fun duck(context: Context) {
        if (focus != null) return
        if (AppSettings.aaAudioRoute(context) != AppSettings.AaAudioRoute.PHONE_DIRECT) return
        val am = context.getSystemService(AudioManager::class.java) ?: return
        val log = logger ?: DiagnosticLogger(context, "assistant-duck").also { logger = it }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .build()
        if (am.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            log.log("music not lowered: focus refused")
            return
        }
        audio = am
        focus = request
        handler.postDelayed(cap, MAX_MS)
        log.log("music lowered for Google Assistant")
    }

    private fun release(why: String) {
        handler.removeCallbacks(cap)
        val request = focus ?: return
        focus = null
        audio?.abandonAudioFocusRequest(request)
        logger?.log("music back up ($why)")
    }
}
