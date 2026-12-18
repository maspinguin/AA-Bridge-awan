package dev.caraalink.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcLyricsTest {

    private val lrc = """
        [ar:Someone]
        [ti:Placeholder]
        [00:01.50]first
        [00:04.2]second
        [00:10.123]
        [01:02.00][00:07.00]repeat
    """.trimIndent()

    @Test
    fun parsesAndSortsTimedLines() {
        val l = LrcLyrics.parse(lrc)
        assertEquals(-1, l.indexAt(0))
        assertEquals("first", l.line(l.indexAt(1_500)))
        assertEquals("first", l.line(l.indexAt(4_199)))
        assertEquals("second", l.line(l.indexAt(4_200)))
        assertEquals("repeat", l.line(l.indexAt(7_000)))
        assertEquals("", l.line(l.indexAt(10_123)))
        assertEquals("repeat", l.line(l.indexAt(62_000)))
        assertEquals("repeat", l.line(l.indexAt(999_000)))
    }

    @Test
    fun nextStart() {
        val l = LrcLyrics.parse(lrc)
        assertEquals(1_500L, l.nextStartMs(-1))
        assertEquals(4_200L, l.nextStartMs(l.indexAt(2_000)))
        assertNull(l.nextStartMs(l.indexAt(62_000)))
    }

    @Test
    fun plainTextHasNoLines() {
        assertTrue(LrcLyrics.parse("no time tags here\nnor here").isEmpty)
    }
}
