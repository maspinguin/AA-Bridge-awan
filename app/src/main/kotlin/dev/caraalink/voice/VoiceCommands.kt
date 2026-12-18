package dev.caraalink.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.lyrics.CarLyrics
import dev.caraalink.settings.AppSettings
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Hands-free next/previous/pause/play for cars whose steering-wheel media
 * buttons never reach the phone (CarbitLink passes only volume and mute).
 * Say the wake word and the command together, "halo awan, lagu berikutnya".
 * The wake word alone opens Google Assistant in Android Auto and replays it
 * there as spoken words, so Assistant greets back first; with that setting
 * off, it answers "Ya?" and takes the next words as the command.
 *
 * Runs Android's own speech recognizer in a loop, on-device when the phone
 * has it, and sends the media key to whatever is playing. Steps aside while
 * Android Auto has the mic open (Assistant) and during calls. Everything
 * runs on the main thread.
 */
object VoiceCommands {

    private const val AWAIT_COMMAND_MS = 8_000L
    /** How long Android Auto gets to open its mic after the wake word before we listen again. */
    private const val ASSISTANT_OPEN_MS = 8_000L
    /** How long Android Auto's mic waits on TTS writing the words out before it goes live without them. */
    private const val PROMPT_SYNTH_MS = 2_500L
    /** Silence before the replayed wake word, so Assistant's listening chime can't clip it. */
    private const val PROMPT_LEAD_MS = 300
    private const val PROMPT_UTTERANCE = "assistant-prompt"
    private const val PROMPT_FILE = "assistant-prompt.wav"
    /** The wake word alone, written out once at start so Assistant opens without waiting on TTS. */
    private const val WAKE_PROMPT_UTTERANCE = "wake-prompt"
    private const val WAKE_PROMPT_FILE = "wake-prompt.wav"
    /**
     * Quiet after a partial result that held only the wake word before acting on it. The
     * recognizer's own end-of-speech wait, before its final result, takes a second or two longer.
     */
    private const val WAKE_SETTLE_MS = 800L
    /**
     * Wait after the session starts before the recognizer and TTS start: the car link, Android
     * Auto and the music are all starting then, and nobody gives a command in the first seconds.
     */
    private const val START_DELAY_MS = 8_000L
    /** Gap between one listen ending and the next; words said in it are lost. */
    private const val RELISTEN_MS = 100L
    private const val SPEAK_TIMEOUT_MS = 5_000L
    private const val UTTERANCE = "voice-reply"

    /** Set by the live Android Auto session; presses its voice button so Google Assistant opens. */
    @Volatile
    var assistantButton: (() -> Boolean)? = null

    /** The wake word for Android Auto's mic to replay once it opens; see [takeAssistantPrompt]. */
    private val assistantPrompt = AtomicReference<AssistantPrompt?>(null)
    /** [wakePromptWord] written out by TTS ahead of time, as 16kHz PCM; null until ready. */
    private var wakePrompt: ByteArray? = null
    private var wakePromptWord: String? = null
    /** The latest partial result that held only the wake word; acted on after [WAKE_SETTLE_MS] of quiet. */
    private var settlingWake: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var logger: DiagnosticLogger? = null
    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    /** Off once the phone said the language has no offline pack; Google's online recognizer then does it. */
    private var preferOffline = true
    /** Last resort: let the recognizer use the phone's own language instead of the one asked for. */
    private var phoneLanguage = false
    private var listening = false
    private var aaMicOpen = false
    private var speaking = false
    /** The voice button was pressed and Android Auto hasn't opened its mic yet; stay off the mic meanwhile. */
    private var assistantPending = false
    /** TTS is writing the words to [PROMPT_FILE] for this prompt; the voice button was already pressed. */
    private var writing: AssistantPrompt? = null
    /** Set once this listen acted, so its final result can't repeat what a partial already did. */
    private var acted = false
    private var awaitingUntil = 0L
    private var failures = 0
    /** Listens that ended with nothing said; logged now and then to show the loop is alive. */
    private var quietListens = 0
    private var heardOnce = false
    private var lastLanguage = VoiceLanguage.ID
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var focus: AudioFocusRequest? = null

    private const val PACK_DOWNLOAD_WAIT_MS = 15_000L

    private val listenRunnable = Runnable { listen() }
    private val wakeSettled = Runnable {
        val ctx = context
        val text = settlingWake
        settlingWake = null
        if (ctx != null && text != null && listening && !acted) wakeAlone(ctx, text, wakeOnly = true)
    }
    private val speakTimeout = Runnable { doneSpeaking() }
    private val assistantTimeout = Runnable {
        if (!assistantPending) return@Runnable
        assistantPending = false
        assistantPrompt.set(null)
        logger?.log("Android Auto didn't open its mic after the voice button; listening again")
        listenSoon(250)
    }
    /** Reads and resamples what TTS wrote, off the main thread, which also draws the car screen. */
    private val wav = Executors.newSingleThreadExecutor { r -> Thread(r, "VoiceCommands-wav").apply { isDaemon = true } }

    /** Starts listening if the owner turned voice commands on; safe to call again. */
    fun start(context: Context) {
        handler.post {
            if (this.context != null || !AppSettings.voiceCommands(context)) return@post
            val app = context.applicationContext
            val log = DiagnosticLogger(app, "voice")
            if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                log.log("no microphone permission; voice commands off")
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(app)) {
                log.log("no speech recognizer on this phone; voice commands off")
                return@post
            }
            this.context = app
            logger = log
            val step = AppSettings.voiceRecognizerStep(app)
            onDevice = step < 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
            preferOffline = step < 2
            phoneLanguage = step >= 3
            failures = 0
            quietListens = 0
            heardOnce = false
            awaitingUntil = 0
            log.log("start wake=\"${AppSettings.voiceWakeWord(app)}\" language=${AppSettings.voiceLanguage(app) ?: "auto"} onDevice=$onDevice step=$step")
            handler.postDelayed(warmUp, START_DELAY_MS)
        }
    }

    private val warmUp = Runnable {
        val app = context ?: return@Runnable
        // Also speaks the wake word into Assistant, so it's needed without spoken replies too.
        if (AppSettings.voiceReply(app) || AppSettings.voiceWakeAssistant(app) || AppSettings.restReminderMinutes(app) > 0) {
            tts = TextToSpeech(app) { status ->
                handler.post {
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (ttsReady && AppSettings.voiceWakeAssistant(app)) prepareWakePrompt(app)
                }
            }.apply {
                setAudioAttributes(speechAttributes)
                setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { handler.post { utteranceEnded(utteranceId, ok = true) } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { handler.post { utteranceEnded(utteranceId, ok = false) } }
                })
            }
        }
        listen()
    }

    fun stop() {
        handler.post {
            if (context == null) return@post
            logger?.log("stop")
            handler.removeCallbacks(warmUp)
            handler.removeCallbacks(listenRunnable)
            handler.removeCallbacks(speakTimeout)
            handler.removeCallbacks(assistantTimeout)
            handler.removeCallbacks(wakeSettled)
            settlingWake = null
            assistantPending = false
            writing = null
            assistantPrompt.set(null)
            wakePrompt = null
            wakePromptWord = null
            runCatching { recognizer?.destroy() }
            recognizer = null
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
            releaseFocus()
            listening = false
            speaking = false
            context = null
        }
    }

    /**
     * Asks the phone to download the on-device speech packs for the voice languages
     * (Android 13+), so commands work offline and without the regular recognizer.
     * The phone shows its own download prompt or notification. Returns false where
     * that isn't possible: older Android, or no on-device recognizer.
     */
    fun downloadLanguagePacks(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) return false
        val log = logger ?: DiagnosticLogger(app, "voice")
        handler.post {
            runCatching {
                val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
                val languages = AppSettings.voiceLanguage(app)?.let { listOf(it) } ?: VoiceLanguage.entries
                for (language in languages) {
                    r.triggerModelDownload(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
                    })
                }
                log.log("asked the phone to download speech packs: ${languages.joinToString { it.tag }}")
                // The requests reach the recognizer service only once it binds; destroying at once could drop them.
                handler.postDelayed({ runCatching { r.destroy() } }, PACK_DOWNLOAD_WAIT_MS)
            }.onFailure { log.log("speech pack download request failed: $it") }
        }
        return true
    }

    /** Android Auto opened (true) or closed its mic; while open, it has the mic to itself. */
    fun setAaMicOpen(open: Boolean) {
        handler.post {
            aaMicOpen = open
            if (open && assistantPending) {
                assistantPending = false
                handler.removeCallbacks(assistantTimeout)
            }
            if (open) cancelListening() else listenSoon(500)
        }
    }

    private fun listenSoon(delayMs: Long) {
        handler.removeCallbacks(listenRunnable)
        handler.postDelayed(listenRunnable, delayMs)
    }

    private fun listen() {
        val ctx = context ?: return
        if (listening || aaMicOpen || speaking || assistantPending) return
        if (inCall(ctx)) {
            listenSoon(3_000)
            return
        }
        val r = recognizer ?: createRecognizer(ctx)
        acted = false
        listening = true
        runCatching { r.startListening(recognizerIntent(ctx)) }.onFailure {
            listening = false
            logger?.log("startListening failed: $it")
            dropRecognizer()
            retry()
        }
    }

    private fun cancelListening() {
        handler.removeCallbacks(listenRunnable)
        handler.removeCallbacks(wakeSettled)
        settlingWake = null
        if (listening) runCatching { recognizer?.cancel() }
        listening = false
    }

    private fun createRecognizer(ctx: Context): SpeechRecognizer {
        val r = if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        } else {
            SpeechRecognizer.createSpeechRecognizer(ctx)
        }
        r.setRecognitionListener(recognitionListener)
        recognizer = r
        return r
    }

    private fun dropRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun recognizerIntent(ctx: Context) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        val language = AppSettings.voiceLanguage(ctx)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        // Auto listens in Indonesian, which also writes English loanwords like "next" and "stop".
        if (!phoneLanguage) putExtra(RecognizerIntent.EXTRA_LANGUAGE, (language ?: VoiceLanguage.ID).tag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        // Auto: let the recognizer tell Indonesian from English itself where it can (Android 14+).
        if (language == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val both = arrayListOf(VoiceLanguage.ID.tag, VoiceLanguage.EN.tag)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, both)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
            putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, both)
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!heardOnce) logger?.log("listening (onDevice=$onDevice)")
            heardOnce = true
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) = heard(partialResults, final = false)

        override fun onResults(results: Bundle?) {
            handler.removeCallbacks(wakeSettled)
            settlingWake = null
            listening = false
            failures = 0
            heard(results, final = true)
            listenSoon(RELISTEN_MS)
        }

        override fun onError(error: Int) {
            // We cancelled this listen ourselves (Android Auto took the mic, or a reply is playing).
            if (!listening) return
            // A listen that ends right after the wake word still answers it, which also listens again.
            val wake = settlingWake
            if (wake != null) {
                handler.removeCallbacks(wakeSettled)
                settlingWake = null
                listening = false
                context?.let { wakeAlone(it, wake, wakeOnly = true) }
                return
            }
            listening = false
            when (error) {
                // Nothing said, or nothing understood: the normal way a quiet listen ends.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    failures = 0
                    if (++quietListens % 50 == 0) logger?.log("$quietListens listens with nothing understood")
                    listenSoon(RELISTEN_MS)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    logger?.log("recognizer has no microphone permission; voice commands off")
                    stop()
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    // Step down until the phone can do it: on-device, then offline, then online, then its own language.
                    when {
                        onDevice -> {
                            logger?.log("on-device recognizer lacks the language (error $error); using the regular recognizer")
                            onDevice = false
                            rememberStep(1)
                            dropRecognizer()
                            // Fetch the pack for next time; this drive goes on with the regular recognizer.
                            context?.let { downloadLanguagePacks(it) }
                        }
                        preferOffline -> {
                            logger?.log("no offline pack for the language (error $error); recognizing online")
                            preferOffline = false
                            rememberStep(2)
                        }
                        !phoneLanguage -> {
                            logger?.log("language unavailable even online (error $error); using the phone's own language")
                            phoneLanguage = true
                            rememberStep(3)
                        }
                        else -> {
                            retry(error)
                            return
                        }
                    }
                    listenSoon(250)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> {
                    dropRecognizer()
                    retry(error)
                }
                else -> retry(error)
            }
        }
    }

    private fun retry(error: Int? = null) {
        failures++
        logger?.log("recognizer error ${error ?: "-"}, retry #$failures")
        if (onDevice && failures >= 3) {
            // Some phones offer an on-device recognizer that never works; Google's regular one usually does.
            logger?.log("on-device recognizer keeps failing; using the regular recognizer")
            onDevice = false
            failures = 0
            rememberStep(1)
            dropRecognizer()
        }
        listenSoon((1_000L * failures).coerceAtMost(10_000L))
    }

    private fun rememberStep(step: Int) {
        val ctx = context ?: return
        if (step > AppSettings.voiceRecognizerStep(ctx)) AppSettings.setVoiceRecognizerStep(ctx, step)
    }

    private fun heard(bundle: Bundle?, final: Boolean) {
        val ctx = context ?: return
        if (acted) return
        val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (texts.isEmpty()) return
        val wake = AppSettings.voiceWakeWord(ctx)
        val awaiting = SystemClock.elapsedRealtime() < awaitingUntil
        val parsed = texts.map { it to VoiceCommandParser.parse(it, wake, awaiting) }
        // What was said in the car stays out of the log unless the owner turned on verbose logging.
        if (final && AppSettings.voiceLogHeard(ctx)) logger?.log("heard ${texts.joinToString(" | ") { "\"$it\"" }}")
        val command = parsed.firstOrNull { it.second.action != null }
        if (command != null) {
            val (text, result) = command
            val action = result.action ?: return
            handler.removeCallbacks(wakeSettled)
            settlingWake = null
            acted = true
            awaitingUntil = 0
            val language = replyLanguage(ctx, result.language)
            logger?.log("heard \"$text\" -> $action ($language)")
            val answer = perform(ctx, action, language)
            if (!final) cancelListening()
            say(answer, language)
        } else if (final && parsed.any { it.second.woke }) {
            wakeAlone(ctx, texts.first(), wakeOnly = parsed.first().second.wakeOnly)
        } else if (!final) {
            // Just the wake word so far: answer it once the speaker goes quiet, not when the
            // recognizer finally ends the listen. Anything more said meanwhile waits for that.
            handler.removeCallbacks(wakeSettled)
            settlingWake = texts.first().takeIf { parsed.first().second.wakeOnly }
            if (settlingWake != null) handler.postDelayed(wakeSettled, WAKE_SETTLE_MS)
        }
    }

    /** The wake word without a media command: open Google Assistant with [said], or answer and await the command. */
    private fun wakeAlone(ctx: Context, said: String, wakeOnly: Boolean) {
        acted = true
        logger?.log("heard wake word alone: \"$said\"")
        if (AppSettings.voiceWakeAssistant(ctx) && openAssistant(ctx, said, wakeOnly)) return
        // Answer, then take the next words as the command.
        awaitingUntil = SystemClock.elapsedRealtime() + AWAIT_COMMAND_MS
        val language = replyLanguage(ctx, null)
        cancelListening()
        say(if (language == VoiceLanguage.ID) "Ya?" else "Yes?", language)
    }

    /**
     * Opens Google Assistant in Android Auto with [said], the words that held the
     * wake word, written out by TTS first so they can be replayed into its mic.
     * False when no Android Auto session is running.
     */
    private fun openAssistant(ctx: Context, said: String, wakeOnly: Boolean): Boolean {
        if (assistantButton == null) return false
        cancelListening()
        acted = true
        awaitingUntil = 0
        assistantPending = true
        handler.removeCallbacks(assistantTimeout)
        handler.postDelayed(assistantTimeout, ASSISTANT_OPEN_MS)
        val ready = wakePrompt
        if (wakeOnly && ready != null && wakePromptWord == AppSettings.voiceWakeWord(ctx)) {
            pressAssistant(AssistantPrompt.of(ready))
            return true
        }
        val engine = tts
        if (engine != null && ttsReady) {
            engine.language = (AppSettings.voiceLanguage(ctx) ?: lastLanguage).locale
            val file = File(ctx.cacheDir, PROMPT_FILE)
            if (engine.synthesizeToFile(said, Bundle(), file, PROMPT_UTTERANCE) == TextToSpeech.SUCCESS) {
                // Press now rather than after TTS: Android Auto opening Assistant and TTS
                // writing the words overlap, and the mic waits for the words if it's first.
                val prompt = AssistantPrompt(SystemClock.elapsedRealtime() + PROMPT_SYNTH_MS)
                writing = prompt
                pressAssistant(prompt)
                return true
            }
        }
        pressAssistant(null)
        return true
    }

    /** Writes the wake word out with TTS now, so saying it alone later opens Assistant at once. */
    private fun prepareWakePrompt(ctx: Context) {
        val engine = tts ?: return
        val word = AppSettings.voiceWakeWord(ctx)
        engine.language = (AppSettings.voiceLanguage(ctx) ?: lastLanguage).locale
        if (engine.synthesizeToFile(word, Bundle(), File(ctx.cacheDir, WAKE_PROMPT_FILE), WAKE_PROMPT_UTTERANCE) == TextToSpeech.SUCCESS) {
            wakePromptWord = word
        }
    }

    private fun utteranceEnded(utteranceId: String?, ok: Boolean) {
        if (utteranceId == WAKE_PROMPT_UTTERANCE) {
            val file = File(context?.cacheDir ?: return, WAKE_PROMPT_FILE)
            readPrompt(file, ok) { pcm ->
                handler.post {
                    if (context == null) return@post
                    wakePrompt = pcm
                    logger?.log(if (pcm != null) "wake word ready for Google Assistant" else "wake word synthesis failed; written out on each use")
                }
            }
            return
        }
        if (utteranceId != PROMPT_UTTERANCE) {
            doneSpeaking()
            return
        }
        val prompt = writing ?: return
        writing = null
        val file = File(context?.cacheDir ?: return, PROMPT_FILE)
        readPrompt(file, ok) { pcm ->
            if (pcm == null) logger?.log("wake word synthesis unusable; Google Assistant hears the live mic only")
            prompt.finish(pcm)
        }
    }

    /** Hands [done], on the [wav] thread, what TTS wrote to [file] as AA mic PCM, or null. */
    private fun readPrompt(file: File, ok: Boolean, done: (ByteArray?) -> Unit) = wav.execute {
        val pcm = if (ok) runCatching { WavPcm.to16kMono(file.readBytes(), PROMPT_LEAD_MS) }.getOrNull() else null
        file.delete()
        done(pcm)
    }

    /** Presses Android Auto's voice button; it opens Google Assistant, takes the mic, and hears [prompt] first. */
    private fun pressAssistant(prompt: AssistantPrompt?) {
        if (!assistantPending) return
        assistantPrompt.set(prompt)
        if (assistantButton?.invoke() != true) {
            logger?.log("voice button not sent; listening again")
            assistantPrompt.set(null)
            writing = null
            assistantPending = false
            handler.removeCallbacks(assistantTimeout)
            listenSoon(250)
            return
        }
        logger?.log(if (prompt != null) "opening Google Assistant, replaying the wake word" else "opening Google Assistant")
    }

    /** For Android Auto's mic, once it opens: the wake word to replay into Assistant, at most once. */
    fun takeAssistantPrompt(): AssistantPrompt? = assistantPrompt.getAndSet(null)

    /** A fixed language setting wins; Auto replies in the language the command was said in. */
    private fun replyLanguage(ctx: Context, spoken: VoiceLanguage?): VoiceLanguage {
        val language = AppSettings.voiceLanguage(ctx) ?: spoken ?: lastLanguage
        lastLanguage = language
        return language
    }

    /** Does [action] and returns what to answer, in [language]. */
    private fun perform(ctx: Context, action: MediaAction, language: VoiceLanguage): String {
        val id = language == VoiceLanguage.ID
        val lyricsOff = if (id) "Lirik belum dinyalakan di pengaturan" else "Lyrics are off in settings"
        return when (action) {
            MediaAction.NEXT -> key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT, if (id) "Lagu berikutnya" else "Next song")
            MediaAction.PREVIOUS -> key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS, if (id) "Lagu sebelumnya" else "Previous song")
            MediaAction.PAUSE -> key(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE, if (id) "Dijeda" else "Paused")
            MediaAction.PLAY -> key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY, if (id) "Diputar" else "Playing")
            MediaAction.SHOW_LYRICS -> if (!CarLyrics.setHidden(ctx, false)) lyricsOff else if (id) "Lirik ditampilkan" else "Showing lyrics"
            MediaAction.HIDE_LYRICS -> if (!CarLyrics.setHidden(ctx, true)) lyricsOff else if (id) "Lirik disembunyikan" else "Lyrics hidden"
            MediaAction.ALWAYS_SHOW_LYRICS ->
                if (!CarLyrics.setStartShown(ctx, true)) lyricsOff else if (id) "Lirik selalu ditampilkan" else "Lyrics always on"
            MediaAction.ALWAYS_HIDE_LYRICS ->
                if (!CarLyrics.setStartShown(ctx, false)) lyricsOff else if (id) "Lirik selalu disembunyikan" else "Lyrics always hidden"
            MediaAction.KARAOKE_ON, MediaAction.KARAOKE_OFF -> when (CarLyrics.setKaraoke(ctx, action == MediaAction.KARAOKE_ON)) {
                CarLyrics.Karaoke.ON -> if (id) "Mode karaoke" else "Karaoke mode"
                CarLyrics.Karaoke.OFF -> if (id) "Karaoke ditutup" else "Karaoke closed"
                CarLyrics.Karaoke.NOT_PARKED -> if (id) "Karaoke hanya bisa saat parkir" else "Karaoke only works while parked"
                CarLyrics.Karaoke.DISABLED -> if (id) "Karaoke belum dinyalakan di pengaturan" else "Karaoke is off in settings"
            }
            MediaAction.NOW_PLAYING -> {
                if (!AppSettings.voiceNowPlaying(ctx)) return if (id) "Perintah ini mati di pengaturan" else "That command is off in settings"
                val playing = try {
                    CarLyrics.nowPlaying(ctx)
                } catch (e: SecurityException) {
                    return if (id) "Izinkan akses notifikasi dulu di pengaturan lirik" else "Allow notification access in the lyrics settings first"
                }
                val (title, artist) = playing ?: return if (id) "Tidak ada lagu yang diputar" else "Nothing is playing"
                when {
                    artist == null -> if (id) "Ini $title" else "This is $title"
                    id -> "Ini $title dari $artist"
                    else -> "This is $title by $artist"
                }
            }
        }
    }

    /** Media keys go to the app that last played, the same one Android Auto shows. */
    private fun key(ctx: Context, code: Int, answer: String): String {
        ctx.getSystemService(AudioManager::class.java)?.let { audio ->
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        return answer
    }

    /**
     * Speaks [text], in the reply language, unasked, e.g. the rest reminder. False when
     * it can't now (no TTS, or Assistant has the mic), so the caller can notify instead.
     */
    fun announce(text: (VoiceLanguage) -> String): Boolean {
        val ctx = context ?: return false
        if (tts == null || !ttsReady || aaMicOpen) return false
        val language = AppSettings.voiceLanguage(ctx) ?: lastLanguage
        say(text(language), language, always = true)
        return true
    }

    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /**
     * Speaks [text] over lowered music, not listening meanwhile so the reply can't trigger itself.
     * [always]: speak even with spoken replies off, for something the owner asked for separately.
     */
    private fun say(text: String, language: VoiceLanguage, always: Boolean = false) {
        val engine = tts
        if (engine == null || !ttsReady || (!always && context?.let { AppSettings.voiceReply(it) } != true)) {
            listenSoon(250)
            return
        }
        cancelListening()
        speaking = true
        engine.language = language.locale
        context?.getSystemService(AudioManager::class.java)?.let { audio ->
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(speechAttributes).build()
            if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = request
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
        handler.postDelayed(speakTimeout, SPEAK_TIMEOUT_MS)
    }

    private fun doneSpeaking() {
        handler.removeCallbacks(speakTimeout)
        releaseFocus()
        if (!speaking) return
        speaking = false
        listenSoon(250)
    }

    private fun releaseFocus() {
        val request = focus ?: return
        focus = null
        context?.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
    }

    private fun inCall(ctx: Context): Boolean {
        val mode = ctx.getSystemService(AudioManager::class.java)?.mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
    }
}
