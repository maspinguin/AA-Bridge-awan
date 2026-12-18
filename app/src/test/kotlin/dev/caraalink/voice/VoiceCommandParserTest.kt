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
        assertEquals(Heard(true, null, null, wakeOnly = true), parse("halo awan"))
        assertEquals(Heard(true, null, null, wakeOnly = false), parse("halo awan navigasi ke rumah"))
    }

    @Test
    fun `short and misheard next and previous`() {
        assertEquals(MediaAction.NEXT, parse("halo awan nex").action)
        assertEquals(MediaAction.NEXT, parse("halo awan neks").action)
        assertEquals(MediaAction.NEXT, parse("halo awan lewati").action)
        assertEquals(MediaAction.PREVIOUS, parse("halo awan prev").action)
    }

    @Test
    fun `only words after the wake word count`() {
        assertEquals(null, parse("next halo awan").action)
    }

    @Test
    fun `wake word is the owner's own`() {
        assertEquals(MediaAction.NEXT, VoiceCommandParser.parse("hey mobil next", "hey mobil").action)
    }

    @Test
    fun `lyrics commands, and they win over pause and play`() {
        assertEquals(Heard(true, MediaAction.HIDE_LYRICS, VoiceLanguage.ID), parse("halo awan sembunyikan lirik"))
        assertEquals(Heard(true, MediaAction.HIDE_LYRICS, VoiceLanguage.ID), parse("halo awan matikan lirik"))
        assertEquals(Heard(true, MediaAction.SHOW_LYRICS, VoiceLanguage.ID), parse("halo awan tampilkan lirik"))
        assertEquals(Heard(true, MediaAction.HIDE_LYRICS, VoiceLanguage.EN), parse("hello awan stop lyrics"))
        assertEquals(Heard(true, MediaAction.SHOW_LYRICS, VoiceLanguage.EN), parse("halo awan show lyrics"))
        assertEquals(MediaAction.PAUSE, parse("halo awan stop").action)
    }

    @Test
    fun `always-lyrics settings win over plain show and hide`() {
        assertEquals(Heard(true, MediaAction.ALWAYS_SHOW_LYRICS, VoiceLanguage.ID), parse("halo awan selalu tampilkan lirik"))
        assertEquals(Heard(true, MediaAction.ALWAYS_HIDE_LYRICS, VoiceLanguage.ID), parse("halo awan selalu sembunyikan lirik"))
        assertEquals(Heard(true, MediaAction.ALWAYS_HIDE_LYRICS, VoiceLanguage.ID), parse("halo awan lirik selalu mati"))
        assertEquals(Heard(true, MediaAction.ALWAYS_SHOW_LYRICS, VoiceLanguage.EN), parse("hello awan always show lyrics"))
        assertEquals(MediaAction.SHOW_LYRICS, parse("halo awan tampilkan lirik").action)
    }

    @Test
    fun `karaoke and what's playing`() {
        assertEquals(Heard(true, MediaAction.KARAOKE_ON, VoiceLanguage.ID), parse("halo awan mode karaoke"))
        assertEquals(Heard(true, MediaAction.KARAOKE_OFF, VoiceLanguage.ID), parse("halo awan keluar karaoke"))
        assertEquals(Heard(true, MediaAction.KARAOKE_OFF, VoiceLanguage.EN), parse("halo awan stop karaoke"))
        assertEquals(Heard(true, MediaAction.NOW_PLAYING, VoiceLanguage.ID), parse("halo awan lagu apa ini"))
        assertEquals(Heard(true, MediaAction.NOW_PLAYING, VoiceLanguage.EN), parse("hello awan what's playing"))
    }
}
