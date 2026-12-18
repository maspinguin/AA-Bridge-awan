package dev.caraalink.aa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import dev.caraalink.voice.AssistantPrompt
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Captures the phone's mic and streams it to [onChunk] as raw PCM, in the
 * 16kHz/16-bit/mono format advertised in [AaServiceDiscovery]'s mic service.
 * Matches the chunking cadence of openauto's
 * `MediaSourceService::onMediaSourceDataReady` loop (read -> send -> read).
 *
 * Routing follows Settings > Android Auto > "Mic / speaker": with
 * `BT_PREFERRED` or `PHONE_DIRECT` (default), [AudioSource.VOICE_RECOGNITION] follows
 * whatever `AudioManager` currently treats as the active communication
 * device, which is the connected BT headset/car kit's SCO mic when one is
 * present (same as any other app's call audio) and the on-device mic
 * otherwise. `DEVICE_ONLY` explicitly turns Bluetooth SCO off first so a
 * paired BT device can't be picked even if connected.
 *
 * [prelude], 16kHz/16-bit/mono PCM, goes out first in place of the mic, at the
 * mic's own pace: the wake word that opened Google Assistant, so it answers that.
 * TTS may still be writing it when the mic opens; see [AssistantPrompt].
 */
class AaMicCapture(
    private val context: Context,
    private val prelude: AssistantPrompt? = null,
    private val onChunk: (ByteArray) -> Unit,
) {

    companion object {
        private const val SAMPLE_RATE = 16_000
        // 20ms per chunk at 16kHz/16-bit/mono.
        private const val CHUNK_BYTES = (SAMPLE_RATE / 50) * 2
    }

    private val logger = DiagnosticLogger(context, "aa-mic")
    private val running = AtomicBoolean(false)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        // Opening the recorder takes tens of ms; doing that on the caller, the AA
        // receive loop, held up video and every other channel each time Assistant opened.
        Thread({
            // Above video decode (URGENT_DISPLAY): a late chunk is a gap in what Assistant hears.
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            capture()
        }, "AaMicCapture").apply { isDaemon = true; start() }
    }

    /** Returns within one chunk (20ms); the capture thread then frees the mic itself. */
    fun stop() {
        running.set(false)
    }

    @SuppressLint("MissingPermission") // caller is responsible for RECORD_AUDIO having been granted
    private fun open(): AudioRecord? {
        if (AppSettings.aaAudioRoute(context) == AppSettings.AaAudioRoute.DEVICE_ONLY) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            runCatching { audioManager?.stopBluetoothSco() }
            runCatching { audioManager?.isBluetoothScoOn = false }
        }
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            logger.log("getMinBufferSize failed: $minBuf")
            return null
        }
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf.coerceAtLeast(CHUNK_BYTES * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            logger.log("AudioRecord init failed")
            rec.release()
            return null
        }
        return rec
    }

    private fun capture() {
        val rec = open()
        if (rec == null) {
            running.set(false)
            return
        }
        try {
            rec.startRecording()
            val buf = ByteArray(CHUNK_BYTES)
            var chunks = 0
            var peak = 0
            var words: ByteArray? = null
            var wordsAt = 0
            var awaiting = prelude
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                for (i in 0 until n - 1 step 2) {
                    peak = maxOf(peak, abs((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)))
                }
                // Once a second: a peak of 0 is Android handing us silence.
                if (++chunks % 50 == 0) {
                    runCatching {
                        logger.log("peak=$peak silenced=${rec.activeRecordingConfiguration?.isClientSilenced} device=${rec.routedDevice?.type}")
                    }
                    peak = 0
                }
                if (awaiting != null) {
                    if (awaiting.ready) {
                        words = awaiting.pcm
                        awaiting = null
                        logger.log(if (words != null) "prelude ${words.size / 32} ms" else "no prelude; live mic")
                    } else if (SystemClock.elapsedRealtime() < awaiting.waitUntil) {
                        // TTS is still writing the words: hold Assistant with silence rather than the cabin.
                        onChunk(ByteArray(n))
                        continue
                    } else {
                        awaiting = null
                        logger.log("prelude not written in time; live mic")
                    }
                }
                val w = words
                if (w != null && wordsAt < w.size) {
                    val chunk = ByteArray(n)
                    w.copyInto(chunk, 0, wordsAt, minOf(wordsAt + n, w.size))
                    wordsAt += n
                    onChunk(chunk)
                    continue
                }
                onChunk(if (n == buf.size) buf.copyOf() else buf.copyOf(n))
            }
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }
}
