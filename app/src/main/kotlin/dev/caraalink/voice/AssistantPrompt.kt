package dev.caraalink.voice

/**
 * The words that opened Google Assistant, as 16kHz PCM for Android Auto's mic to
 * replay first. Assistant is opened while TTS is still writing them, so the two
 * overlap instead of one waiting on the other; if the mic opens first, it sends
 * silence until [ready], or until [waitUntil] (elapsedRealtime) and then goes live.
 */
class AssistantPrompt(val waitUntil: Long) {

    @Volatile
    var pcm: ByteArray? = null
        private set

    /** Set after [pcm], so a reader that sees it also sees the words. */
    @Volatile
    var ready = false
        private set

    /** [pcm] null: writing the words failed, go live. */
    fun finish(pcm: ByteArray?) {
        this.pcm = pcm
        ready = true
    }

    companion object {
        fun of(pcm: ByteArray) = AssistantPrompt(0L).apply { finish(pcm) }
    }
}
