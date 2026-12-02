package dev.caraalink.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandParserTest {

    private fun parse(text: String, awaiting: Boolean = false) = VoiceCommandParser.parse(text, "halo awan", awaiting)

    @Test
    fun `wake word and command in one breath, either language`() {
        assertEquals(Heard(true, MediaAction.NEXT, VoiceLanguage.ID), parse("Halo Awan, lagu berikutnya"))
        assertEquals(Heard(true, MediaAction.PREVIOUS, VoiceLanguage.ID), parse("halo awan sebelumnya"))
        assertEquals(Heard(true, MediaAction.NEXT, VoiceLanguage.EN), parse("hello awan next song"))
        assertEquals(Heard(true, MediaAction.PAUSE, VoiceLanguage.EN), parse("Hallo Awan pause"))
        assertEquals(Heard(true, MediaAction.PLAY, VoiceLanguage.ID), parse("halo awan putar musik"))
    }

    @Test
    fun `whole words decide, so resume is not next and previous beats play`() {
        assertEquals(MediaAction.PLAY, parse("halo awan lanjutkan").action)
        assertEquals(MediaAction.NEXT, parse("halo awan lanjut").action)
        assertEquals(MediaAction.PREVIOUS, parse("halo awan putar lagu sebelumnya").action)
    }

    @Test
    fun `a misheard letter in the name still wakes`() {
        assertEquals(MediaAction.NEXT, parse("halo awal berikutnya").action)
        assertEquals(MediaAction.NEXT, parse("halo awang next").action)
    }

    @Test
    fun `without the wake word nothing happens unless a command is awaited`() {
        assertEquals(Heard(false, null, null), parse("lagu berikutnya"))
        assertEquals(Heard(false, null, null), parse("halo semua next"))
        assertEquals(Heard(false, MediaAction.NEXT, VoiceLanguage.ID), parse("lagu berikutnya", awaiting = true))
    }

    @Test
    fun `wake word alone wakes with no action`() {
        assertEquals(Heard(true, null, null), parse("halo awan"))
    }

    @Test
    fun `only words after the wake word count`() {
        assertEquals(null, parse("next halo awan").action)
    }

    @Test
    fun `wake word is the owner's own`() {
        assertEquals(MediaAction.NEXT, VoiceCommandParser.parse("hey mobil next", "hey mobil").action)
    }
}
