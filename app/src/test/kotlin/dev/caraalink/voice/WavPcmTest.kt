package dev.caraalink.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavPcmTest {

    private fun wav(rate: Int, channels: Int, bits: Int, samples: ShortArray, dataSize: Int? = null): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort(it) }
        return ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + samples.size * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort())
            putInt(rate); putInt(rate * channels * bits / 8); putShort((channels * bits / 8).toShort()); putShort(bits.toShort())
            put("data".toByteArray()); putInt(dataSize ?: (samples.size * 2)); put(data.array())
        }.array()
    }

    private fun shorts(pcm: ByteArray): List<Int> {
        val b = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        return List(pcm.size / 2) { b.getShort(it * 2).toInt() }
    }

    @Test
    fun `16 kHz mono passes through after the silent lead`() {
        val out = WavPcm.to16kMono(wav(16_000, 1, 16, shortArrayOf(1, -2, 300)), leadMs = 1)!!
        assertEquals(List(16) { 0 } + listOf(1, -2, 300), shorts(out))
    }

    @Test
    fun `24 kHz stereo keeps the first channel and two of every three frames`() {
        val samples = shortArrayOf(0, 9, 300, 9, 600, 9, 900, 9, 1200, 9, 1500, 9)
        val out = WavPcm.to16kMono(wav(24_000, 2, 16, samples))!!
        assertEquals(listOf(0, 450, 900, 1350), shorts(out))
    }

    @Test
    fun `an unset data size reads to the end`() {
        val out = WavPcm.to16kMono(wav(16_000, 1, 16, shortArrayOf(5, 6), dataSize = 0))!!
        assertArrayEquals(byteArrayOf(5, 0, 6, 0), out)
    }

    @Test
    fun `other formats are refused`() {
        assertNull(WavPcm.to16kMono(wav(16_000, 1, 8, shortArrayOf(1))))
        assertNull(WavPcm.to16kMono(ByteArray(4)))
    }
}
