// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.util

// Preserve the original substitutions, including F → G#, for existing arrangements.
internal object PitchSpelling {
    fun increaseTone(tone: String): String = when (tone) {
        "A#" -> "B"
        "B#" -> "C#"
        "C#" -> "D"
        "D#" -> "E"
        "E#" -> "F#"
        "F#" -> "G"
        "G#" -> "A"
        "H#" -> "C#"
        "Ab" -> "A"
        "Bb" -> "B"
        "Cb" -> "C"
        "Db" -> "D"
        "Eb" -> "E"
        "Fb" -> "F"
        "Gb" -> "G"
        "Hb" -> "H"
        "A" -> "A#"
        "B" -> "C"
        "C" -> "C#"
        "D" -> "D#"
        "E" -> "F"
        "F" -> "G#"
        "G" -> "G#"
        "H" -> "C"
        else -> ""
    }

    fun decreaseTone(tone: String): String = when (tone) {
        "A#" -> "A"
        "B#" -> "B"
        "C#" -> "C"
        "D#" -> "D"
        "E#" -> "E"
        "F#" -> "F"
        "G#" -> "G"
        "H#" -> "H"
        "Ab" -> "G"
        "Bb" -> "A"
        "Cb" -> "A#"
        "Db" -> "C"
        "Eb" -> "D"
        "Fb" -> "D#"
        "Gb" -> "F"
        "Hb" -> "A"
        "A" -> "G#"
        "B" -> "A#"
        "C" -> "B"
        "D" -> "C#"
        "E" -> "D#"
        "F" -> "E"
        "G" -> "F#"
        "H" -> "A#"
        else -> ""
    }
}
