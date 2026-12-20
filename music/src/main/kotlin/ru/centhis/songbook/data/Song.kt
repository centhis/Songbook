// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import java.io.InputStream
import java.io.OutputStream
import ru.centhis.songbook.util.Chord
import ru.centhis.songbook.util.ChordNotation

class Song(val lines: List<String>) {
    internal val tokens = lines.map(ChordNotation::tokens)
    internal val usesH = ChordNotation.usesH(tokens)

    fun symbols(semitones: Int): List<Chord> = tokens.asSequence().flatten()
        .map { it.resolve(semitones, usesH) }.distinctBy { it.name }.toList()

    fun chords(semitones: Int): List<String> = symbols(semitones).map { it.name }

    companion object {
        fun read(input: InputStream) = Song(input.bufferedReader().readLines())

        fun write(output: OutputStream, lines: List<String>) {
            val writer = output.bufferedWriter()
            for (line in lines) writer.appendLine(line)
            writer.flush()
        }
    }
}
