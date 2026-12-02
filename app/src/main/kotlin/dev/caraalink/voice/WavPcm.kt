package dev.caraalink.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Turns the WAV that TextToSpeech.synthesizeToFile writes into the AA mic's own format. */
object WavPcm {

    const val MIC_RATE = 16_000

    /**
     * A 16-bit PCM WAV of any rate and channel count as 16kHz/16-bit/mono PCM,
     * first channel only, with [leadMs] of silence in front. Null for anything else.
     */
    fun to16kMono(wav: ByteArray, leadMs: Int = 0): ByteArray? {
        if (wav.size < 12 || ascii(wav, 0) != "RIFF" || ascii(wav, 8) != "WAVE") return null
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var rate = 0
        var channels = 0
        var bits = 0
        var pos = 12
        while (pos + 8 <= wav.size) {
            val size = b.getInt(pos + 4)
            val body = pos + 8
            when (ascii(wav, pos)) {
                "fmt " -> {
                    channels = b.getShort(body + 2).toInt()
                    rate = b.getInt(body + 4)
                    bits = b.getShort(body + 14).toInt()
                }
                "data" -> {
                    if (bits != 16 || channels < 1 || rate <= 0) return null
                    // A streamed WAV may leave the size unset; then the data runs to the end.
                    val dataSize = if (size <= 0 || size > wav.size - body) wav.size - body else size
                    val frames = dataSize / (2 * channels)
                    if (frames == 0) return null
                    val lead = MIC_RATE * leadMs / 1000 * 2
                    val outFrames = (frames.toLong() * MIC_RATE / rate).toInt()
                    val out = ByteArray(lead + outFrames * 2)
                    fun sample(frame: Int) = b.getShort(body + frame * 2 * channels).toInt()
                    for (i in 0 until outFrames) {
                        val at = i.toDouble() * rate / MIC_RATE
                        val j = at.toInt()
                        val a = sample(j)
                        val v = a + ((sample(minOf(j + 1, frames - 1)) - a) * (at - j)).toInt()
                        out[lead + 2 * i] = v.toByte()
                        out[lead + 2 * i + 1] = (v shr 8).toByte()
                    }
                    return out
                }
            }
            if (size < 0) return null
            pos = body + size + (size and 1)
        }
        return null
    }

    private fun ascii(bytes: ByteArray, at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
}
