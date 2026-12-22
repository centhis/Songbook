// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.abs
import ru.centhis.songbook.reader.ScrollConfig as C

private val englishNuclei = Regex("[aeiouy]+")
private val frenchNuclei = Regex("[aàâäeéèêëiîïoôöuùûüyœæ]+")
private val silentE = Regex("(?<=[^aeiouy])e$")
private val syllabicLe = Regex("[^aeiouy]le$")

/** Approximate sung syllables. Silent endings and vowel groups depend on diction. */
fun syllables(word: String, language: LyricLanguage): Int {
    val text = word.lowercase()
    return when (language) {
        LyricLanguage.RU -> text.count { it in "аеёиоуыэюя" }
        LyricLanguage.EN -> englishNuclei.findAll(
            if (syllabicLe.containsMatchIn(text)) text else silentE.replace(text, "")
        ).count()
        LyricLanguage.FR -> frenchNuclei.findAll(text.removeSuffix("es").removeSuffix("e")).count()
    }.coerceAtLeast(if (language == LyricLanguage.RU && text.all { it in "вксжбл" }) 0 else 1)
}

class PerformanceScore(val words: List<String>, language: LyricLanguage) {
    init { require(words.isNotEmpty()) }
    val starts = words.runningFold(0) { sum, word -> sum + syllables(word, language) }
    fun position(at: Double): Double {
        val segment = starts.binarySearch(at.toInt()).let { if (it < 0) -it - 2 else it }
            .coerceIn(words.indices)
        val width = starts[segment + 1] - starts[segment]
        return (segment + (at - starts[segment]) / width.coerceAtLeast(1))
            .coerceIn(0.0, words.lastIndex.toDouble())
    }
}

class RecognitionWindow(private val last: Int, start: Int) {
    private var center = start
    var recovering = false
        private set
    var range = bounds()
        private set

    private fun bounds(): IntRange {
        val scale = if (recovering) C.expand else 1
        return maxOf(0, center - C.behind * scale)..minOf(last, center + C.ahead * scale)
    }

    fun update(predicted: Int, missingMs: Long) {
        val lost = missingMs > C.lostMs
        if (lost == recovering && abs(predicted - center) < C.shift) return
        center = predicted.coerceIn(0, last)
        recovering = lost
        range = bounds()
    }
}

/** One actually rendered lyric row. Its pitch includes the chord/space up to the next row. */
data class PrintedLine(val words: IntRange, val top: Int, val bottom: Int)

class ScoreLayout(val lines: List<PrintedLine>, private val contentHeight: Int) {
    fun line(word: Int): Int = lines.indexOfFirst { word in it.words }.coerceAtLeast(0)

    fun target(score: PerformanceScore, predicted: Double, msPerSyllable: Double, scroll: Int, height: Int,
               edgeFactor: Double? = null): Double {
        if (lines.isEmpty() || height <= 0 || msPerSyllable <= 0) return 0.0
        val first = line(predicted.toInt())
        val end = minOf(lines.size, first + C.lookaheadRows)
        val row = lines[first]
        val bottom = lines.getOrNull(end)?.top ?: contentHeight
        val count = score.starts[lines[end - 1].words.last + 1] - score.starts[row.words.first]
        val base = (bottom - row.top).coerceAtLeast(0) * 1000.0 / (count.coerceAtLeast(1) * msPerSyllable)
        if (edgeFactor != null) return base * edgeFactor
        val error = ((row.top + row.bottom) / 2.0 - scroll) / height - 0.5
        return base * (1.0 + error.coerceIn(-C.maxCorrection, C.maxCorrection))
    }
}
