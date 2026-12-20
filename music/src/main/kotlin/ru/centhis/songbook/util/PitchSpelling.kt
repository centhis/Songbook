// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.util

internal object PitchSpelling {
    private val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun pitch(note: String, german: Boolean): Int {
        val base = when (note.first()) {
            'C', 'С' -> 0
            'D' -> 2
            'E', 'Е' -> 4
            'F' -> 5
            'G' -> 7
            'A', 'А' -> 9
            'B', 'В' -> if (german && note.length == 1) 10 else 11
            'H', 'Н' -> 11
            else -> error("Invalid note")
        }
        return base + when (note.last()) {
            '#', '♯' -> 1
            'b', '♭' -> -1
            else -> 0
        }
    }

    fun write(pitch: Int, german: Boolean) = when (val n = pitch.mod(12)) {
        10 -> if (german) "B" else "A#"
        11 -> if (german) "H" else "B"
        else -> names[n]
    }
}
