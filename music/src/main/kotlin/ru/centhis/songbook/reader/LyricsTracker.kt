package ru.centhis.songbook.reader

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

private val lyricWordPattern = Regex(
    """[\p{L}\p{N}][\p{L}\p{M}\p{N}]*(?:['’ʼ‐‑-][\p{L}\p{N}][\p{L}\p{M}\p{N}]*)*"""
)
private val wordSeparators = Regex("['’ʼ‐‑-]")
private val combiningMarks = Regex("\\p{M}+")
private val repeatedLetters = Regex("(.)\\1+")

/** UTF-16 coordinates in the original lyric, including internal apostrophes and hyphens. */
fun lyricWords(text: String): List<IntRange> =
    lyricWordPattern.findAll(text).map { it.range }.toList()

/**
 * Aligns cumulative speech-recognition hypotheses to the printed lyrics. A final
 * hypothesis commits the new position; partial hypotheses share the same anchor.
 */
class LyricsTracker(
    private val words: List<String>,
    val startIndex: Int = 0,
    val window: IntRange = words.indices,
) {
    private data class Token(val spelling: String, val wordIndex: Int) {
        val comparison = comparison(spelling)
        val collapsed = repeatedLetters.replace(comparison, "$1")
    }

    private data class Alignment(
        val start: Int,
        val end: Int,
        val count: Int,
        val exactCount: Int,
        val longestExactRun: Int,
        val score: Int
    )

    private val printedWords = window.flatMap { index ->
        val word = words[index]
        lyricWordPattern.findAll(word).map { token(it.value, index) }.toList()
    }
    private val tokens = printedWords.flatMap { word ->
        word.spelling.split(wordSeparators).map { token(it, word.wordIndex) }
    }
    private var next = tokens.indexOfFirst { it.wordIndex >= startIndex.coerceAtLeast(0) }
        .let { if (it < 0) tokens.size else it }

    private val occurrences = tokens.groupingBy { it.comparison }.eachCount()
    // Supplied by the audio thread before each chunk, in original word indices.
    var expectedWord: Double? = null
    private var history = emptyList<String>()
    var confirmedPosition: Int? = null
        private set

    val position: Int get() = tokens.getOrNull(next)?.wordIndex ?: words.size

    fun independentTracker() = LyricsTracker(words, startIndex, window)

    fun inWindow(visible: IntRange, cursor: Int): LyricsTracker {
        val start = if (cursor in visible) cursor + 1 else visible.first
        return LyricsTracker(words, start, visible)
    }

    /** A match from either stream updates the shared anchor, without counting
     * the two readings of the same sound as two independent confirmations. */
    fun follow(index: Int, rewind: Boolean = false) {
        val after = tokens.indexOfFirst { it.wordIndex > index }.let { if (it == -1) tokens.size else it }
        if (!rewind && after <= next) return
        next = after
        displayed = index
        partial = null
        history = emptyList()
    }

    fun expectedVocabulary(size: Int = 16): Set<String> =
        printedWords.asSequence().dropWhile { it.wordIndex < (tokens.getOrNull(next)?.wordIndex ?: words.size) }
            .take(size).map { it.spelling }.toSet()

    private var partial: Alignment? = null
    private var displayed = startIndex.coerceIn(0, words.size) - 1

    /**
     * Returns the last matching original word index, or null when there is
     * insufficient evidence. Each call contains the entire current utterance.
     */
    fun accept(text: String, isFinal: Boolean): Int? {
        val heard = lyricWordPattern.findAll(text.replace("[unk]", " "))
            .flatMap { word -> word.value.lowercase(Locale.ROOT).split(wordSeparators).asSequence() }
            .map(::comparison)
            .toList()
        // Only committed words from preceding utterances may support a new
        // hypothesis. Vosk rewrites (and sometimes retracts) its partials.
        val current = heard.takeLast(32)
        val local = if (current.isEmpty() && isFinal) partial else align(current)
        val recovery = if (current.isNotEmpty() && (local == null || local.count < 3)) {
            recover(history + current, history.size)
        } else null
        val selected = when {
            recovery == null -> local
            local == null || recovery.end >= local.end || recovery.count > local.count + 1 -> recovery
            else -> local
        }
        val match = selected?.let(::timedRepeat)
        confirmedPosition = null
        // A noisy three-word partial can coincide with another verse. Wait
        // for a final result or more context before a large relocation.
        if (!isFinal && match != null && abs(match.start - next) > 12 && match.count < 4 &&
            (match === selected || abs(tokens[match.end].wordIndex - (expectedWord ?: -1.0)) > 3)
        ) {
            partial = null
            return null
        }
        if (isFinal) {
            partial = null
            if (match != null) {
                next = match.end + 1
                if (match.count >= 3 || distinctivePair(match.start, match.end)) {
                    confirmedPosition = tokens[match.end].wordIndex
                }
            }
            history = when {
                match != null && match.count >= 2 -> emptyList()
                current.isEmpty() -> history.drop(3)
                else -> (history + current).takeLast(10)
            }
        } else {
            partial = match
        }
        if (match == null) return null
        val wordIndex = tokens[match.end].wordIndex
        // Partial revisions can shorten a hypothesis. Keep its highlight until
        // more evidence arrives, but allow a strong match to relocate the song.
        if (wordIndex < displayed && !isFinal && match.end >= next) return null
        displayed = wordIndex
        return wordIndex
    }

    /**
     * Only include words and phrases from the current viewport.
     */
    fun grammar(): List<String> {
        val phrases = linkedSetOf("[unk]")
        for (word in printedWords) phrases += word.spelling
        for (token in tokens) phrases += token.spelling
        for (start in tokens.indices) {
            for (length in 2..6) {
                if (start + length <= tokens.size) {
                    phrases += tokens.subList(start, start + length).joinToString(" ") { it.spelling }
                }
            }
        }
        // Preserve contractions in phrase candidates for models with a dictionary
        // containing whole forms such as "don't" and "l'amour".
        for (start in printedWords.indices) {
            for (length in 2..3) {
                if (start + length <= printedWords.size) {
                    phrases += printedWords.subList(start, start + length).joinToString(" ") { it.spelling }
                }
            }
        }
        return phrases.toList()
    }

    private fun distinctivePair(first: Int, last: Int): Boolean {
        val a = tokens[first].comparison
        val b = tokens[last].comparison
        return first != last && a.length >= 5 && b.length >= 5 && a.length + b.length >= 12 &&
            occurrences[a] == 1 && occurrences[b] == 1
    }

    /** Find ordered anchors anywhere, even when Vosk split the phrase at
     * breathing pauses. Only paths ending in this utterance can move the cursor. */
    private fun recover(heard: List<String>, boundary: Int): Alignment? {
        val paths = arrayOfNulls<Alignment>(tokens.size)
        var best: Alignment? = null
        for ((h, word) in heard.withIndex()) {
            if (word.length < 3) continue
            // Descending traversal prevents a single word matching twice.
            for (end in tokens.indices.reversed()) {
                if (tokens[end].comparison != word) continue
                var path = Alignment(end, end, 1, 1, 1, EXACT)
                for (previous in maxOf(0, end - 10) until end) {
                    val prior = paths[previous] ?: continue
                    if (tokens[previous].comparison == word) continue
                    val score = prior.score + EXACT - minOf(3, end - previous - 1)
                    if (score > path.score) {
                        path = Alignment(prior.start, end, prior.count + 1, prior.count + 1, 1, score)
                    }
                }
                if (path.score >= (paths[end]?.score ?: 0)) paths[end] = path
                if (h < boundary || path.count < 2) continue
                val strong = path.count >= 3 && path.score >= 10 || distinctivePair(path.start, end)
                val nearby = path.start in next..(next + 6) && path.score >= 7
                if ((strong || nearby) && better(path, best)) best = path
            }
        }
        return best
    }

    private fun align(heard: List<String>): Alignment? {
        if (heard.isEmpty() || tokens.isEmpty()) return null
        val strengths = Array(heard.size) { heardIndex ->
            val word = heard[heardIndex]
            val collapsed = repeatedLetters.replace(word, "$1")
            IntArray(tokens.size) { lyricIndex -> strength(word, collapsed, tokens[lyricIndex]) }
        }
        var best: Alignment? = null
        for (heardStart in heard.indices) {
            for (start in tokens.indices) {
                val first = strengths[heardStart][start]
                if (first == 0) continue
                val candidate = extend(heard, strengths, heardStart, start, first)
                if (eligible(candidate) && better(candidate, best)) best = candidate
            }
        }
        return best
    }

    private fun extend(
        heard: List<String>,
        strengths: Array<IntArray>,
        heardStart: Int,
        start: Int,
        first: Int
    ): Alignment {
        var end = start
        var count = 1
        var exactCount = if (first == EXACT) 1 else 0
        var exactRun = exactCount
        var longestExactRun = exactRun
        var noise = 0
        var score = first
        for (heardIndex in heardStart + 1 until heard.size) {
            if (end == tokens.lastIndex) break
            val expected = end + 1
            val available = strengths[heardIndex]
            if (available[expected] == 0 && heard[heardIndex] == tokens[end].comparison) {
                // The singer can repeat a word without advancing the printed lyrics.
                continue
            }
            var selected = -1
            var selectedScore = 0
            for (index in expected..(expected + MAX_SKIPPED_WORDS).coerceAtMost(tokens.lastIndex)) {
                val weight = available[index]
                val value = weight - 2 * (index - expected)
                if (weight > 0 && value > selectedScore) {
                    selected = index
                    selectedScore = value
                }
            }
            if (selected < 0) {
                noise++
                continue
            }
            count++
            score += selectedScore - noise.coerceAtMost(2)
            if (available[selected] == EXACT) {
                exactCount++
                exactRun = if (selected == expected && noise == 0) exactRun + 1 else 1
                longestExactRun = maxOf(longestExactRun, exactRun)
            } else {
                exactRun = 0
            }
            noise = 0
            end = selected
        }
        return Alignment(start, end, count, exactCount, longestExactRun, score)
    }

    private fun eligible(candidate: Alignment): Boolean {
        val distance = candidate.start - next
        val strong = candidate.longestExactRun >= 3 ||
            (candidate.count >= 4 && candidate.exactCount >= 3)
        if (candidate.end < next) {
            // Several matching words distinguish a repeated passage from the
            // singer briefly repeating the last word of the previous utterance.
            return strong
        }
        return when {
            distance < -6 || distance > 12 -> strong
            distance > 3 -> candidate.count >= 2 && candidate.exactCount >= 1 ||
                candidate.exactCount == 1 && tokens[candidate.end].comparison.let {
                    it.length >= 6 && occurrences[it] == 1 ||
                        distance <= 6 && it.length >= 4 && tokens.subList(next, minOf(next + 12, tokens.size))
                            .count { token -> token.comparison == it } == 1
                }
            candidate.count > 1 -> true
            candidate.start <= next -> true
            else -> candidate.exactCount == 1 && tokens[candidate.start].comparison.length >= 3
        }
    }

    private fun better(candidate: Alignment, best: Alignment?): Boolean {
        if (best == null) return true
        if (expectedWord == null && samePhrase(candidate, best)) {
            val ahead = candidate.end >= next
            if (ahead != (best.end >= next)) return ahead
        }
        val score = candidate.score - distancePenalty(candidate)
        val bestScore = best.score - distancePenalty(best)
        return when {
            score != bestScore -> score > bestScore
            candidate.exactCount != best.exactCount -> candidate.exactCount > best.exactCount
            abs(candidate.start - next) != abs(best.start - next) ->
                abs(candidate.start - next) < abs(best.start - next)
            else -> candidate.start > best.start
        }
    }

    /** Only move an alignment to an identical printed passage. Compare the
     * last heard word, since partial results include earlier words too. */
    private fun timedRepeat(match: Alignment): Alignment {
        val target = expectedWord ?: return match
        if (target < window.first || target > window.last + 1) return match
        val span = match.end - match.start
        val single = span == 0
        val word = tokens[match.end].comparison
        if (occurrences[word] == 1) return match
        var winner = match.end
        var distance = abs(tokens[winner].wordIndex - target)
        for (end in span until tokens.size) {
            if (tokens[end].comparison != word) continue
            // An isolated common word is ambiguous. Require matching printed
            // neighbours to identify a repeated line, not just a repeated word.
            if (single && !sameContext(match.end, end)) continue
            if (!identical(match.start, end - span, span)) continue
            val difference = abs(tokens[end].wordIndex - target)
            if (difference < distance || difference == distance && winner < next && end >= next) {
                winner = end
                distance = difference
            }
        }
        return if (winner == match.end) match else match.copy(start = winner - span, end = winner)
    }

    private fun sameContext(first: Int, second: Int): Boolean =
        (-2..0).any { offset ->
            val a = first + offset
            val b = second + offset
            a >= 0 && b >= 0 && maxOf(a, b) + 2 < tokens.size && identical(a, b, 2)
        }

    private fun identical(a: Int, b: Int, span: Int) =
        (0..span).all { i -> tokens[a + i].comparison == tokens[b + i].comparison }

    private fun samePhrase(a: Alignment, b: Alignment): Boolean {
        if (a.count < 2 || a.count != b.count || a.score != b.score || a.exactCount != b.exactCount ||
            a.end - a.start != b.end - b.start || a.start == b.start) return false
        return identical(a.start, b.start, a.end - a.start)
    }

    private fun distancePenalty(candidate: Alignment): Int {
        val distance = abs(candidate.start - next)
        val penalty = when {
            distance <= 3 -> distance
            distance <= 12 -> 4
            else -> 7
        }
        return penalty + if (candidate.end < next) 3 else 0
    }

    private companion object {
        const val EXACT = 5
        const val MAX_SKIPPED_WORDS = 2

        private fun token(value: String, index: Int): Token {
            val spelling = value.lowercase(Locale.ROOT).replace('’', '\'').replace('ʼ', '\'')
            return Token(spelling, index)
        }

        private fun comparison(value: String): String =
            combiningMarks.replace(
                Normalizer.normalize(value, Normalizer.Form.NFD)
                    .replace("и\u0306", "й"),
                ""
            ).replace("œ", "oe")

        private fun strength(heard: String, collapsed: String, token: Token): Int {
            val expected = token.comparison
            if (heard == expected) return EXACT
            if (heard.isNotEmpty() && expected.isNotEmpty() &&
                heard.length != expected.length && collapsed == token.collapsed
            ) return 4
            if (minOf(heard.length, expected.length) < 5 || abs(heard.length - expected.length) > 1) {
                return 0
            }
            return if (oneEditApart(heard, expected)) 3 else 0
        }

        private fun oneEditApart(first: String, second: String): Boolean {
            val shorter = if (first.length <= second.length) first else second
            val longer = if (first.length <= second.length) second else first
            var shortIndex = 0
            var longIndex = 0
            var edits = 0
            while (shortIndex < shorter.length && longIndex < longer.length) {
                if (shorter[shortIndex] == longer[longIndex]) {
                    shortIndex++
                    longIndex++
                } else {
                    if (++edits > 1) return false
                    if (shorter.length == longer.length) shortIndex++
                    longIndex++
                }
            }
            return edits + longer.length - longIndex <= 1
        }
    }
}
