// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.abs
import ru.centhis.songbook.reader.ScrollConfig as C

data class Hypothesis(val text: String, val final: Boolean)
data class LyricMatch(val index: Int, val phrase: String, val confirmed: Boolean, val firstIndex: Int = index)

/**
 * Online max-product Viterbi in log space. Each beam entry is the best path
 * ending at a different token. A frame fuses simultaneous observations once.
 */
class PerformancePosition(private val score: PerformanceScore) {
    private data class Token(val word: Int, val value: String)
    private val tokens = score.words.flatMapIndexed { index, word ->
        pieces(word).map { Token(index, comparison(it)) }
    }
    private data class Path(val end: Int, val value: Double, val exactRun: Int, val time: Long)
    private var beam = emptyList<Path>()
    val candidates get() = beam.map { tokens[it.end].word }
    private var lastReported = -1
    private var lastReportTime: Long? = null

    fun reset() {
        beam = emptyList()
        lastReported = -1
        lastReportTime = null
    }

    fun step(
        results: List<Hypothesis>, window: IntRange, predicted: Double, activeMs: Long, msPerSyllable: Double,
    ): LyricMatch? {
        val readings = results.mapNotNull { result ->
            // A word on either side of unknown audio is not an exact consecutive pair.
            val heard = pieces(result.text.substringAfterLast("[unk]")).takeLast(C.maxPhrase).map(::comparison)
            if (heard.isEmpty()) null else heard to result.final
        }
        if (readings.isEmpty()) return null
        val next = mutableListOf<Path>()
        val start = tokens.binarySearchBy(window.first) { it.word }.let { if (it < 0) -it - 1 else it }
        var first = start
        while (first > 0 && tokens[first - 1].word in window) first--
        val exactWords = readings.map { it.first.last() }.filterTo(mutableSetOf()) { heard ->
            tokens.asSequence().drop(first).takeWhile { it.word <= window.last }.any { it.value == heard }
        }
        for (end in first until tokens.size) {
            val token = tokens[end]
            if (token.word > window.last) break
            var best = Double.NEGATIVE_INFINITY
            var run = 0
            var votes = 0
            for ((heard, final) in readings) {
                val exact = heard.last() == token.value
                if (!exact && (heard.last() in exactWords || !similar(heard.last(), token.value))) continue
                var suffix = if (exact) 1 else 0
                while (exact && suffix < heard.size && end - suffix >= first &&
                    heard[heard.lastIndex - suffix] == tokens[end - suffix].value) suffix++
                val quality = (if (exact) C.exactReward * suffix else C.fuzzyReward) +
                    (if (final) C.finalReward else 0.0)
                best = maxOf(best, quality)
                run = maxOf(run, suffix)
                votes++
            }
            if (votes == 0) continue
            val distance = abs(token.word - predicted)
            val emission = best + (votes - 1) * C.agreementReward -
                minOf(distance, C.maxPenaltyWords.toDouble()) * C.predictionCost
            var winner: Path? = null
            for (prior in beam) {
                val elapsed = activeMs - prior.time
                if (elapsed > C.pathMemoryMs) continue
                val previous = tokens[prior.end].word
                val drift = score.starts[token.word] - score.starts[previous] - elapsed / msPerSyllable
                val consecutive = end == prior.end + 1 && elapsed > 0
                val continued = when {
                    run == 0 -> 0
                    consecutive -> maxOf(run, prior.exactRun + 1)
                    end == prior.end -> maxOf(run, prior.exactRun)
                    else -> run
                }
                val transition = (if (consecutive) C.continuationReward else 0.0) -
                    C.jumpCost * minOf(abs(drift), C.maxPenaltyWords.toDouble())
                val value = prior.value + transition + emission
                if (winner == null || value > winner.value) winner = Path(end, value, continued, activeMs)
            }
            next += winner ?: Path(end, emission, run, activeMs)
        }
        if (next.isEmpty()) return null
        val ranked = next.sortedByDescending { it.value }.distinctBy { tokens[it.end].word }.take(C.beam)
        beam = ranked.map { it.copy(value = it.value - ranked.first().value) }
        val elapsed = lastReportTime?.let { activeMs - it } ?: Long.MAX_VALUE
        val path = beam.firstOrNull {
            val word = tokens[it.end].word
            val far = abs(word - predicted) > C.nearWords
            val from = tokens[it.end - it.exactRun.coerceAtLeast(1) + 1].word
            val relocation = it.exactRun >= C.relocationRun && word - from + 1 >= C.relocationRun
            // A delayed revision must not rewind progress or skip a whole verse
            // within the same syllable, even if its suffix matches a printed line.
            if (!far && word >= lastReported) return@firstOrNull true
            if (!relocation) return@firstOrNull false
            val syllables = abs(score.starts[word] - score.starts[lastReported.coerceAtLeast(0)])
            // An early accidental three-word phrase must not skip a verse.
            // Expire this speed prior when the previous path itself has expired.
            val minimum = (syllables * msPerSyllable * C.fastestTempoRatio).toLong()
                .coerceIn(C.minimumAnchorAgeMs, C.pathMemoryMs)
            elapsed >= minimum
        } ?: return null
        val index = tokens[path.end].word
        if (lastReported == index) return null
        lastReported = index
        lastReportTime = activeMs
        val from = tokens[(path.end - path.exactRun.coerceIn(1, C.maxPhrase) + 1).coerceAtLeast(0)].word
        return LyricMatch(index, score.words.subList(from, index + 1).joinToString(" "), path.exactRun >= C.anchorRun && from != index, from)
    }
}
