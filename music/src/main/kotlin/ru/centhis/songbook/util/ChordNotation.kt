// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.util

/** One written chord. Pitches use C = 0, independent of the song's spelling convention. */
@ConsistentCopyVisibility
data class Chord internal constructor(
    val name: String,
    val root: Int,
    val intervals: List<Int>,
    val bass: Int?,
    val position: Int?,
) {
    val key: String get() = "$root:${intervals.joinToString(",")}:${bass ?: "-"}:${position ?: "-"}"
}

internal data class ChordToken(
    val range: IntRange,
    val note: String,
    val suffix: String,
    val bass: String,
    val fret: String,
) {
    fun resolve(shift: Int, german: Boolean): Chord {
        val root = PitchSpelling.pitch(note, german) + shift
        val low = bass.takeIf { it.isNotEmpty() }?.let { (PitchSpelling.pitch(it, german) + shift).mod(12) }
        val name = buildString {
            append(if (shift == 0) note else PitchSpelling.write(root, german))
            append(suffix)
            if (low != null) append('/').append(if (shift == 0) bass else PitchSpelling.write(low, german))
            append(fret)
        }
        return Chord(name, root.mod(12), ChordNotation.intervals.getValue(suffix), low,
            ChordNotation.positions.indexOf(fret.removeSurrounding("(", ")")).takeIf { it > 0 })
    }
}

internal object ChordNotation {
    // Alternative spellings share their formula and the saved fingering.
    val intervals = buildMap {
        fun quality(vararg aliases: String, tones: List<Int>) = aliases.forEach { put(it, tones) }
        quality("", "maj", "M", tones = listOf(0, 4, 7))
        quality("m", "m5", "min", "−", tones = listOf(0, 3, 7))
        quality("5", tones = listOf(0, 7))
        quality("sus", "sus4", "4", tones = listOf(0, 5, 7))
        quality("sus2", "2", tones = listOf(0, 2, 7))
        quality("aug", "+", "5+", "#5", tones = listOf(0, 4, 8))
        quality("m5+", "m#5", "m+5", tones = listOf(0, 3, 8))
        quality("dim", "°", "m-5", "mb5", tones = listOf(0, 3, 6))
        quality("dim7", "°7", tones = listOf(0, 3, 6, 9))
        quality("6", tones = listOf(0, 4, 7, 9))
        quality("m6", tones = listOf(0, 3, 7, 9))
        quality("7", tones = listOf(0, 4, 7, 10))
        quality("m7", "min7", tones = listOf(0, 3, 7, 10))
        quality("maj7", "Maj7", "M7", "+7", "Δ7", tones = listOf(0, 4, 7, 11))
        quality("mMaj7", "mM7", "mmaj7", "m+7", tones = listOf(0, 3, 7, 11))
        quality("m7-5", "m7b5", "m7(b5)", "ø7", tones = listOf(0, 3, 6, 10))
        quality("7-5", "7b5", tones = listOf(0, 4, 6, 10))
        quality("7+5", "7#5", "aug7", tones = listOf(0, 4, 8, 10))
        quality("7sus", "7sus4", tones = listOf(0, 5, 7, 10))
        quality("7sus2", tones = listOf(0, 2, 7, 10))
        quality("add9", "add2", tones = listOf(0, 4, 7, 2))
        quality("madd9", "madd2", tones = listOf(0, 3, 7, 2))
        quality("9", tones = listOf(0, 4, 7, 10, 2))
        quality("m9", tones = listOf(0, 3, 7, 10, 2))
        quality("maj9", "M9", tones = listOf(0, 4, 7, 11, 2))
        quality("7b9", "7-9", "7(b9)", "9-", "-9", tones = listOf(0, 4, 7, 10, 1))
        quality("7#9", "7+9", "7(#9)", tones = listOf(0, 4, 7, 10, 3))
        quality("11", tones = listOf(0, 4, 7, 10, 2, 5))
        quality("m11", tones = listOf(0, 3, 7, 10, 2, 5))
        quality("13", tones = listOf(0, 4, 7, 10, 2, 9))
        quality("m13", tones = listOf(0, 3, 7, 10, 2, 9))
        quality("7#11", "7(#11)", tones = listOf(0, 4, 7, 10, 6))
    }
    val positions = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII")
    private const val NOTE = """[A-HАВСЕН][#b♯♭]?"""
    private val suffixes = intervals.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val symbol = Regex("""(?<![\p{L}\d])($NOTE)($suffixes)(?:/($NOTE))?(\([IVX]+\))?(?![\p{L}\d#♯♭])""")
    private val tablature = Regex("""[-\d|]{10,}""")
    private val annotation = Regex("""(?iu)^\s*\[?(?:вступление|проигрыш|куплет|припев|бридж|intro|verse|chorus|bridge|instrumental|outro|couplet|refrain)\s*\d*\s*[\]:]?\s*""")
    private val repeats = Regex("""(?iu)(?:[×хx]\s*\d+|\d+\s*(?:р|p|раза?|times)\.?|\bor\b|\bno3\b)""")
    private val separators = Regex("""[\s\p{Z}|/:\[\](){},.;*+\-–—↑↓⇩]+""")

    fun isTabLine(line: String) = tablature.containsMatchIn(line)

    /** Only accept a whole chord row. A stray A, Am or C in lyrics must stay a word. */
    fun tokens(line: String): List<ChordToken> {
        if (isTabLine(line)) return emptyList()
        val start = annotation.find(line)?.value?.length ?: 0
        val result = mutableListOf<ChordToken>()
        var offset = start
        fun decoration(end: Int): Boolean {
            val part = line.substring(offset, end)
            return part.isEmpty() || separators.matches(part) ||
                separators.replace(repeats.replace(part, ""), "").isEmpty()
        }
        for (match in symbol.findAll(line, start)) {
            if (!decoration(match.range.first)) return emptyList()
            val (note, suffix, bass, fret) = match.destructured
            result += ChordToken(match.range, note, suffix, bass, fret)
            offset = match.range.last + 1
        }
        if (result.isEmpty() || !decoration(line.length)) return emptyList()
        if (result.size == 1 && line.trim() in listOf("А", "С", "В")) return emptyList()
        return result
    }

    fun usesH(rows: List<List<ChordToken>>) = rows.any { tokens ->
        tokens.any { it.note.startsWith('H') || it.bass.startsWith('H') || it.note.startsWith('Н') || it.bass.startsWith('Н') }
    }
}
