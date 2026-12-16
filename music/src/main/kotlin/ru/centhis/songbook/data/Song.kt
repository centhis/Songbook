package ru.centhis.songbook.data

import java.io.InputStream
import java.io.OutputStream
import ru.centhis.songbook.util.ChordNotation

class Song(val lines: List<String>) {
    private val chordNames = lines
        .filter(ChordNotation::isChordLine)
        .flatMap(ChordNotation::words)
        .distinct()

    fun chords(semitones: Int): List<String> =
        chordNames.map { ChordNotation.transposeChord(it, semitones) }

    companion object {
        fun read(input: InputStream) = Song(input.bufferedReader().readLines())

        fun write(output: OutputStream, lines: List<String>) {
            val writer = output.bufferedWriter()
            for (line in lines) writer.appendLine(line)
            writer.flush()
        }
    }
}
