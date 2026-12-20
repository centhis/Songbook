// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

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

internal fun comparison(value: String): String = combiningMarks.replace(
    Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace("и\u0306", "й"), ""
).replace("œ", "oe")

internal fun spellings(text: String) = lyricWordPattern.findAll(text.lowercase(Locale.ROOT))
    .map { it.value.replace('’', '\'').replace('ʼ', '\'') }.toList()

internal fun pieces(text: String) = spellings(text).flatMap { it.split(wordSeparators) }

internal fun similar(a: String, b: String): Boolean =
    repeatedLetters.replace(a, "$1") == repeatedLetters.replace(b, "$1") ||
        minOf(a.length, b.length) >= ScrollConfig.minFuzzyLength && abs(a.length - b.length) <= 1 && oneEditApart(a, b)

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

/** Vocabulary covers the performance window, including both spellings of contractions. */
class SongVocabulary(words: List<String>, window: IntRange) {
    private val printedWords = window.flatMap { spellings(words[it]) }
    private val tokens = printedWords.flatMap { it.split(wordSeparators) }

    fun grammar(): List<String> {
        val phrases = linkedSetOf("[unk]")
        for (word in printedWords) phrases += word
        for (token in tokens) phrases += token
        for (start in tokens.indices) {
            for (length in 2..ScrollConfig.maxPhrase) {
                if (start + length <= tokens.size) {
                    phrases += tokens.subList(start, start + length).joinToString(" ")
                }
            }
        }
        // Preserve contractions in phrase candidates for models with a dictionary
        // containing whole forms such as "don't" and "l'amour".
        for (start in printedWords.indices) {
            for (length in 2..ScrollConfig.contractionPhrase) {
                if (start + length <= printedWords.size) {
                    phrases += printedWords.subList(start, start + length).joinToString(" ")
                }
            }
        }
        return phrases.toList()
    }

}
