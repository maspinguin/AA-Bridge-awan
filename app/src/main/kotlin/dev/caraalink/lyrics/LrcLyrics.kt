package dev.caraalink.lyrics

/** Time-synced lyrics from an LRC file: each line with the millisecond it starts at, sorted. */
class LrcLyrics private constructor(private val times: LongArray, private val lines: Array<String>) {

    val isEmpty: Boolean get() = times.isEmpty()

    /** Index of the line playing at [positionMs], or -1 before the first. Binary search, no allocation. */
    fun indexAt(positionMs: Long): Int {
        var lo = 0
        var hi = times.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    fun line(index: Int): String = lines[index]

    fun lineOrNull(index: Int): String? = lines.getOrNull(index)

    /** When the line after [index] starts, or null after the last one. */
    fun nextStartMs(index: Int): Long? = if (index + 1 < times.size) times[index + 1] else null

    companion object {
        private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

        /** Lines without a time tag (metadata like `[ar:...]`) are skipped; one line may carry several tags. */
        fun parse(lrc: String): LrcLyrics {
            val entries = ArrayList<Pair<Long, String>>()
            for (raw in lrc.lineSequence()) {
                var at = 0
                val starts = ArrayList<Long>(1)
                while (true) {
                    val m = TIME_TAG.find(raw, at)?.takeIf { it.range.first == at } ?: break
                    val (min, sec, frac) = m.destructured
                    val fracMs = when (frac.length) {
                        0 -> 0
                        1 -> frac.toInt() * 100
                        2 -> frac.toInt() * 10
                        else -> frac.take(3).toInt()
                    }
                    starts += min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs
                    at = m.range.last + 1
                }
                if (starts.isEmpty()) continue
                val text = raw.substring(at).trim()
                for (start in starts) entries += start to text
            }
            entries.sortBy { it.first }
            return LrcLyrics(
                LongArray(entries.size) { entries[it].first },
                Array(entries.size) { entries[it].second },
            )
        }
    }
}
