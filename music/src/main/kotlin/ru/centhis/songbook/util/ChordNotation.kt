// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.util

import kotlin.math.abs

internal object ChordNotation {
    private const val TONE = """[ABCDEFGH*][#b]?"""
    private val tones = Regex(TONE)
    private val chordTokens = Regex("""\s*?${TONE}[mmaj]*+[-+5679]*+[sus2sus4dim]*+[add9]*+[*]*+""")
    private val controls = Regex("""\p{C}""")
    private val spaces = Regex(" +")
    private val tablature = Regex("""[\-\d|]{10,}""")

    fun words(line: String): List<String> = controls.replace(line, "").trim { it <= ' ' }.split(spaces)

    // A capital initial alone does not make “Bonjour” or “Hello” a chord.
    fun isChordLine(line: String): Boolean {
        val clean = controls.replace(line, "").trim()
        return chordTokens.findAll(clean).count() == words(clean).size &&
            chordTokens.replace(clean, "").none { it.isLetter() }
    }

    fun isTabLine(line: String): Boolean = tablature.containsMatchIn(line)

    fun transposeLine(line: String, semitones: Int): String {
        if (semitones == 0) return line
        return chordTokens.findAll(controls.replace(line, "")).joinToString("") { token ->
            val chord = token.value.trim { it <= ' ' }
            // Keep the reader's existing pattern-based substitution for annotated chords.
            val pattern = runCatching { Regex(chord) }.getOrElse { Regex.fromLiteral(chord) }
            pattern.replace(token.value) { transposeChord(chord, semitones) }
        }
    }

    fun transposeChord(chord: String, semitones: Int): String {
        var transposed = chord
        repeat(abs(semitones)) {
            val matches = tones.findAll(transposed).toList()
            for (match in matches) {
                val tone = match.value
                val replacement = if (semitones > 0) {
                    PitchSpelling.increaseTone(tone)
                } else {
                    PitchSpelling.decreaseTone(tone)
                }
                transposed = transposed.replace(tone, replacement)
            }
        }
        return transposed
    }
}
