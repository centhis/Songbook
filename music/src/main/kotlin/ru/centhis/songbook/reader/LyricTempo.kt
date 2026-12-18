package ru.centhis.songbook.reader

/**
 * Estimates the singer's pace from advancing recognition matches. The projected
 * position is a fractional index into the original lyric words, for scrolling.
 */
class LyricTempo(private val words: List<LyricWord>) {
    private data class Match(val index: Int, val millis: Long)

    private val lineEnds = words.indices.filter { index ->
        index == words.lastIndex || words[index].line != words[index + 1].line
    }
    private val intervals = ArrayDeque<Double>()
    private var alternative: Double? = null
    private var last: Match? = null

    fun matched(index: Int, millis: Long) {
        if (index !in words.indices) return
        val previous = last
        if (previous != null) {
            val distance = index - previous.index
            val elapsed = millis - previous.millis
            when {
                elapsed < 0 || elapsed > MAX_GAP_MILLIS ||
                    distance < 0 || distance > MAX_SAMPLE_WORDS ||
                    lineAt(index) - lineAt(previous.index) > MAX_PROJECTED_LINES -> resetTempo()
                distance == 0 -> return
                elapsed > 0 -> {
                    val interval = elapsed.toDouble() / distance
                    when {
                        interval > MAX_MILLIS_PER_WORD -> resetTempo()
                        interval >= MIN_MILLIS_PER_WORD -> observe(interval)
                    }
                }
            }
        }
        last = Match(index, millis)
    }

    /**
     * Uses the same monotonic clock as [matched]. After a short grace period,
     * extrapolation can fill a recognition gap of at most two sung source lines.
     * Chord lines and other gaps in source coordinates do not count toward it.
     */
    fun projected(millis: Long): Double? {
        val anchor = last ?: return null
        if (intervals.size < 2) return null
        val elapsed = millis - anchor.millis
        if (elapsed <= MATCH_GRACE_MILLIS) return null
        val limit = lineEnds[(lineAt(anchor.index) + MAX_PROJECTED_LINES).coerceAtMost(lineEnds.lastIndex)]
        if (limit == anchor.index) return null
        return (anchor.index + (elapsed - MATCH_GRACE_MILLIS) / median()).coerceAtMost(limit.toDouble())
    }

    private fun observe(interval: Double) {
        if (intervals.isNotEmpty() && !similar(interval, median())) {
            // A single outlier is likely an irregular recognition update. Two
            // consistent new intervals can establish a genuinely different pace.
            val pending = alternative
            if (pending != null && similar(interval, pending)) {
                resetTempo()
                intervals.addLast(pending)
            } else {
                alternative = interval
                return
            }
        }
        alternative = null
        if (intervals.size == WINDOW_SIZE) intervals.removeFirst()
        intervals.addLast(interval)
    }

    private fun resetTempo() {
        intervals.clear()
        alternative = null
    }

    private fun median(): Double {
        val sorted = intervals.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    private fun similar(first: Double, second: Double): Boolean =
        maxOf(first, second) <= minOf(first, second) * 2

    private fun lineAt(index: Int): Int {
        val result = lineEnds.binarySearch(index)
        return if (result >= 0) result else -result - 1
    }

    private companion object {
        const val WINDOW_SIZE = 5
        const val MAX_PROJECTED_LINES = 2
        const val MAX_SAMPLE_WORDS = 16
        const val MAX_GAP_MILLIS = 12_000L
        const val MIN_MILLIS_PER_WORD = 140.0
        const val MAX_MILLIS_PER_WORD = 2_000.0
        const val MATCH_GRACE_MILLIS = 350L
    }
}
