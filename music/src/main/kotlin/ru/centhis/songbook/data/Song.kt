package ru.centhis.songbook.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import ru.centhis.songbook.util.ChordNotation

class Song(val lines: List<String>) {
    private val chordNames = lines
        .filter(ChordNotation::isChordLine)
        .flatMap(ChordNotation::words)
        .distinct()

    fun chords(semitones: Int): List<String> =
        chordNames.map { ChordNotation.transposeChord(it, semitones) }

    companion object {
        fun read(file: File): Song = Song(file.readLines())

        fun write(file: File, lines: List<String>, staging: File) {
            val temporaryFile = File.createTempFile(".song-", ".tmp", staging)
            try {
                temporaryFile.bufferedWriter().use { writer ->
                    for (line in lines) {
                        writer.write(line)
                        writer.newLine()
                    }
                }
                Files.move(temporaryFile.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                temporaryFile.delete()
            }
        }
    }
}
