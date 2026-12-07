package dev.caraalink.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings

/**
 * Lowers the music while Google Assistant listens and answers. With the phone
 * playing music itself ("phone plays music" route), Android Auto leaves ducking
 * to the car, which here never hears the music. So the music stayed loud over
 * Assistant's answer and, worse, over the driver's own words at the phone's mic.
 *
 * Holds a may-duck audio focus from Android Auto opening its mic until
 * Assistant's spoken answer ends; Android then lowers the app that had focus
 * (the music player), not Assistant, which plays without taking focus.
 * Everything runs on the main thread.
 */
object AssistantDucking {

    /** After the mic closes, how long Assistant gets to start answering. */
    private const val ANSWER_START_MS = 2_000L
    /** Quiet after Assistant's answer before the music comes back up. */
    private const val ANSWER_END_MS = 800L
    /** The music always comes back up after this, whatever happened. */
    private const val MAX_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var audio: AudioManager? = null
    private var logger: DiagnosticLogger? = null
    private var focus: AudioFocusRequest? = null
    private var micOpen = false
    private var answering = false

    private val release = Runnable { release("done") }
    private val cap = Runnable { release("time limit") }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val speaking = configs.any { it.audioAttributes.usage in SPEECH_USAGES }
            if (speaking == answering) return
            answering = speaking
            logger?.log("assistant answer ${if (speaking) "playing" else "ended"}")
            if (focus == null || micOpen) return
            handler.removeCallbacks(release)
            if (!speaking) handler.postDelayed(release, ANSWER_END_MS)
        }
    }

    private val SPEECH_USAGES = setOf(
        AudioAttributes.USAGE_ASSISTANT,
        AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
    )

    /** Android Auto opened (true) or closed its mic. */
    fun setAaMicOpen(context: Context, open: Boolean) {
        val app = context.applicationContext
        handler.post {
            micOpen = open
            if (open) duck(app) else if (focus != null) {
                // Assistant answers after the mic closes; wait for that answer to play and end.
                handler.removeCallbacks(release)
                if (!answering) handler.postDelayed(release, ANSWER_START_MS)
            }
        }
    }

    private fun duck(context: Context) {
        handler.removeCallbacks(release)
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
        answering = false
        runCatching { am.registerAudioPlaybackCallback(playback, handler) }
        handler.postDelayed(cap, MAX_MS)
        log.log("music lowered for Google Assistant")
    }

    private fun release(why: String) {
        handler.removeCallbacks(release)
        handler.removeCallbacks(cap)
        val request = focus ?: return
        focus = null
        audio?.let { am ->
            runCatching { am.unregisterAudioPlaybackCallback(playback) }
            am.abandonAudioFocusRequest(request)
        }
        logger?.log("music back up ($why)")
    }
}
