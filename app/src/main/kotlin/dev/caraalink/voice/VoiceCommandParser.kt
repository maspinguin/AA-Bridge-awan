package dev.caraalink.voice

import java.util.Locale

enum class VoiceLanguage(val tag: String, val locale: Locale) {
    ID("id-ID", Locale("id", "ID")),
    EN("en-US", Locale.US),
}

/**
 * Media keys, plus the song lyrics on the car screen: shown or hidden for this drive,
 * or ALWAYS_*, which also saves whether lyrics show when a drive starts.
 */
enum class MediaAction {
    NEXT, PREVIOUS, PAUSE, PLAY,
    SHOW_LYRICS, HIDE_LYRICS, ALWAYS_SHOW_LYRICS, ALWAYS_HIDE_LYRICS,
    /** Parked-only big lyrics; see CarLyrics.setKaraoke. */
    KARAOKE_ON, KARAOKE_OFF,
    /** "lagu apa ini?": says the title and artist. */
    NOW_PLAYING,
}

/**
 * What one recognizer transcript held: the wake word, a media action, and the language that action was said in.
 * [wakeOnly] is the wake word with nothing after it.
 */
data class Heard(val woke: Boolean, val action: MediaAction?, val language: VoiceLanguage?, val wakeOnly: Boolean = false)

/**
 * Turns a recognizer transcript like "halo awan lagu berikutnya" into a [Heard].
 * Matches whole words, so "lanjutkan" (resume) never reads as "lanjut" (next).
 */
object VoiceCommandParser {

    /** Recognizers spell the greeting several ways; all of them are "halo". */
    private val GREETINGS = setOf("hallo", "hello", "helo", "haloo", "hai", "hay")

    private data class Phrase(val words: List<String>, val action: MediaAction, val language: VoiceLanguage)

    private fun phrases(action: MediaAction, language: VoiceLanguage, vararg texts: String) =
        texts.map { Phrase(tokens(it), action, language) }

    // Checked in this order: "putar lagu sebelumnya" is PREVIOUS, not PLAY,
    // "selalu tampilkan lirik" is the setting, not just SHOW_LYRICS, and
    // "matikan lirik" / "stop lyrics" hide the lyrics instead of pausing the music.
    // "stop karaoke" and "keluar karaoke" before plain "karaoke".
    private val PHRASES = phrases(MediaAction.NOW_PLAYING, VoiceLanguage.ID, "lagu apa ini", "ini lagu apa", "lagu apa", "judul lagu", "siapa penyanyinya") +
        phrases(MediaAction.NOW_PLAYING, VoiceLanguage.EN, "what song is this", "what song", "what s playing", "what is playing", "song name") +
        phrases(MediaAction.KARAOKE_OFF, VoiceLanguage.ID, "keluar karaoke", "tutup karaoke", "matikan karaoke", "selesai karaoke", "sudah karaoke") +
        phrases(MediaAction.KARAOKE_OFF, VoiceLanguage.EN, "exit karaoke", "stop karaoke", "close karaoke", "karaoke off") +
        phrases(MediaAction.KARAOKE_ON, VoiceLanguage.ID, "mode karaoke", "mulai karaoke", "nyalakan karaoke", "karaokean", "karaoke") +
        phrases(MediaAction.KARAOKE_ON, VoiceLanguage.EN, "karaoke mode", "start karaoke", "karaoke on") +
        phrases(MediaAction.ALWAYS_SHOW_LYRICS, VoiceLanguage.ID, "selalu tampilkan lirik", "lirik selalu tampil", "lirik selalu muncul", "lirik selalu nyala") +
        phrases(MediaAction.ALWAYS_SHOW_LYRICS, VoiceLanguage.EN, "always show lyrics", "lyrics always on", "always show lyric") +
        phrases(MediaAction.ALWAYS_HIDE_LYRICS, VoiceLanguage.ID, "selalu sembunyikan lirik", "lirik selalu sembunyi", "lirik selalu disembunyikan", "lirik selalu mati") +
        phrases(MediaAction.ALWAYS_HIDE_LYRICS, VoiceLanguage.EN, "always hide lyrics", "lyrics always off", "always hide lyric") +
        phrases(MediaAction.HIDE_LYRICS, VoiceLanguage.ID, "sembunyikan lirik", "matikan lirik", "tutup lirik", "hilangkan lirik", "lirik mati", "lirik off") +
        phrases(MediaAction.HIDE_LYRICS, VoiceLanguage.EN, "hide lyrics", "hide lyric", "lyrics off", "turn off lyrics", "stop lyrics", "no lyrics") +
        phrases(MediaAction.SHOW_LYRICS, VoiceLanguage.ID, "tampilkan lirik", "munculkan lirik", "nyalakan lirik", "buka lirik", "lirik nyala", "lirik on") +
        phrases(MediaAction.SHOW_LYRICS, VoiceLanguage.EN, "show lyrics", "show lyric", "lyrics on", "turn on lyrics") +
        phrases(MediaAction.PREVIOUS, VoiceLanguage.ID, "lagu sebelumnya", "sebelumnya", "mundur", "kembali") +
        phrases(MediaAction.PREVIOUS, VoiceLanguage.EN, "previous", "previus", "prev", "last song", "go back", "back") +
        phrases(MediaAction.NEXT, VoiceLanguage.ID, "lagu berikutnya", "lagu selanjutnya", "berikutnya", "selanjutnya", "ganti lagu", "lanjut", "lewati") +
        // The Indonesian recognizer often writes "next" as "nex" or "neks".
        phrases(MediaAction.NEXT, VoiceLanguage.EN, "next", "nex", "neks", "skip") +
        phrases(MediaAction.PAUSE, VoiceLanguage.ID, "jeda", "berhenti", "hentikan", "diam") +
        phrases(MediaAction.PAUSE, VoiceLanguage.EN, "pause", "stop") +
        phrases(MediaAction.PLAY, VoiceLanguage.ID, "lanjutkan", "putar", "mainkan", "nyalakan musik") +
        phrases(MediaAction.PLAY, VoiceLanguage.EN, "play", "resume")

    fun tokens(text: String): List<String> =
        text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            .map { if (it in GREETINGS) "halo" else it }

    /**
     * [awaiting] is true for a few seconds after the wake word alone was heard:
     * then the command counts without saying the wake word again.
     */
    fun parse(text: String, wakeWord: String, awaiting: Boolean = false): Heard {
        val words = tokens(text)
        val wake = tokens(wakeWord)
        val afterWake = wakeEnd(words, wake)
        val rest = when {
            afterWake != null -> words.subList(afterWake, words.size)
            awaiting -> words
            else -> return Heard(woke = false, action = null, language = null)
        }
        val phrase = PHRASES.firstOrNull { contains(rest, it.words) }
        return Heard(woke = afterWake != null, action = phrase?.action, language = phrase?.language, wakeOnly = afterWake == words.size)
    }

    /** Index just past the wake word in [words], or null when it isn't there. */
    private fun wakeEnd(words: List<String>, wake: List<String>): Int? {
        if (wake.isEmpty()) return null
        for (start in 0..words.size - wake.size) {
            if (wake.indices.all { close(words[start + it], wake[it]) }) return start + wake.size
        }
        return null
    }

    /** "awan" also matches "awal" or "awang": recognizers often miss one letter of an unusual name. */
    private fun close(heard: String, expected: String): Boolean =
        heard == expected || (expected.length >= 4 && editDistance(heard, expected) <= 1)

    private fun contains(words: List<String>, phrase: List<String>): Boolean =
        (0..words.size - phrase.size).any { start -> phrase.indices.all { words[start + it] == phrase[it] } }

    private fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
