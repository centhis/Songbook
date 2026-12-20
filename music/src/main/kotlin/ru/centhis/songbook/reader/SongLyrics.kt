// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import ru.centhis.songbook.util.ChordNotation

/** Stable source coordinates, independent of font size, wrapping and key. */
data class LyricWord(val text: String, val line: Int, val columns: IntRange)

fun songLyrics(lines: List<String>): List<LyricWord> = buildList {
    lines.forEachIndexed { index, line ->
        val range = sungRange(line) ?: return@forEachIndexed
        for (word in lyricWords(line)) {
            if (word.first in range) add(LyricWord(line.substring(word), index, word))
        }
    }
}

private val capo = Regex("""(?iu)^\s*(?:каподастр|capo|capodastre)\b.*\d.*$""")
private val heading = Regex(
    """(?iu)^\s*\[?(?:вступление|проигрыш|куплет|припев|бридж|intro|verse|chorus|bridge|outro|couplet|refrain)\s*\d*\s*(?:]|:|$)\s*"""
)
private val repeats = Regex("""(?iu)(?:[}×хx]\s*[×хx]?\s*\d+|\d+\s*(?:р|p|раза?|times)\.?)""")
private val chord = Regex("""[A-HАВСЕН](?:#|b)?(?:m|maj|min|dim|aug|sus|add|[+\d])*(?:/[A-H](?:#|b)?)?""")

private fun sungRange(line: String): IntRange? {
    if (capo.matches(line) || ChordNotation.isTabLine(line) || ChordNotation.isChordLine(line)) return null
    val start = heading.find(line)?.range?.last?.plus(1) ?: 0
    val body = line.substring(start)
    val parts = repeats.replace(body, "").split(' ', '\t', '|', '-', ',', ':').filter { it.isNotBlank() }
    if (parts.isEmpty() || parts.all(chord::matches) && parts.any { it.first() in 'A'..'H' }) return null
    return start until line.length
}

private val french = setOf(
    "je", "tu", "il", "elle", "nous", "vous", "ils", "elles", "moi", "toi", "avec", "pour", "sur",
    "une", "un", "les", "le", "la", "des", "de", "du", "et", "en", "est", "suis", "dans", "pas",
    "que", "qui", "mon", "ma", "mes", "ta", "tes", "ton", "ne", "ce", "au", "aux", "plus", "tout",
    "amour", "jour", "nuit", "vie", "toujours", "jamais", "bonjour", "soleil", "coeur", "comme",
)
private val english = setOf(
    "the", "of", "i", "you", "my", "me", "we", "your", "and", "love", "is", "are", "in", "to",
    "that", "it", "with", "this", "on", "for", "don't", "i'm", "be", "when", "what", "all", "no",
)
private val elision = Regex("^(?:[cdjlmnst]|qu)['’]")
private val accents = Regex("[àâçéèêëîïôœùûüÿ]")

enum class LyricLanguage { RU, EN, FR }

/** Offline heuristic for a single dominant language. Short or mixed songs can be overridden. */
fun detectLanguage(words: List<String>): LyricLanguage {
    var russian = 0
    var latin = 0
    var score = 0
    for (raw in words) {
        val word = raw.lowercase()
        russian += word.count { it in 'а'..'я' || it == 'ё' }
        latin += word.count { it in 'a'..'z' }
        score += when {
            word in english -> -1
            accents.containsMatchIn(word) || elision.containsMatchIn(word) -> 2
            word in french -> 1
            else -> 0
        }
    }
    return when {
        russian > latin -> LyricLanguage.RU
        score > 0 -> LyricLanguage.FR
        else -> LyricLanguage.EN
    }
}
