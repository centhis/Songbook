// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.reader.SongLayout
import ru.centhis.songbook.reader.SongRow

class SongTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun load(vararg lines: String): Song {
        val file = folder.newFile()
        file.writeText(lines.joinToString("\n", postfix = "\n"))
        return file.inputStream().use(Song::read)
    }

    @Test
    fun readsUniqueChordsInOrderAndKeepsOriginalKey() {
        val song = load("Am  C  Am", "Пробная строка", "Dm", "Припев")
        assertEquals(listOf("A#m", "C#", "D#m"), song.chords(1))
        assertEquals(listOf("Am", "C", "Dm"), song.chords(0))
    }

    @Test
    fun preservesSpacingAndClassifiesLines() {
        val song = load("Am    C", "Пробная строка")
        assertEquals(
            listOf(SongRow("Am    C", true, 0, 0), SongRow("Пробная строка", false, 1, 0)),
            SongLayout.rows(song.lines, 80, 0),
        )
    }

    @Test
    fun readsSavedTextWithCyrillicAndEmptyLines() {
        val lines = listOf("Куплет", "", "Ёж и ёлка")
        val target = folder.newFile()
        target.outputStream().use { Song.write(it, lines) }
        assertEquals(lines, target.inputStream().use(Song::read).lines)
    }

    @Test
    fun splitsChordAndLyricRowsAtTheSameColumn() {
        val song = load("Am      Dm", "sing now and later")
        assertEquals(
            listOf(
                SongRow("A#m", true, 0, 0),
                SongRow("sing now", false, 1, 0),
                SongRow("D#m", true, 0, 8),
                SongRow(" and", false, 1, 8),
                SongRow(" later", false, 1, 12),
            ),
            SongLayout.rows(song.lines, 8, 1),
        )
        assertEquals(
            listOf("Am      ", "sing now", "Dm", " and", " later"),
            SongLayout.rows(song.lines, 8, 0).map(SongRow::text),
        )
    }

    @Test
    fun leavesTablatureUnbrokenAndUntransposed() {
        val tab = "E|----------10---|-12"
        assertEquals(listOf(SongRow(tab, false, 0, 0)), SongLayout.rows(load(tab).lines, 8, 2))
        assertEquals(
            listOf(SongRow("A#", true, 0, 0), SongRow(tab, false, 1, 0)),
            SongLayout.rows(load("A", tab).lines, 8, 1),
        )
    }

    @Test
    fun preservesLegacyTranspositionSpellings() {
        val song = load("F H Bb C#", "lyrics")
        assertEquals(listOf("G#", "C", "B", "D"), song.chords(1))
        assertEquals(listOf("E", "A#", "A", "C"), song.chords(-1))
        assertEquals(SongRow("G# C B D", true, 0, 0), SongLayout.rows(song.lines, 80, 1).first())
    }

    @Test
    fun laysOutFinalChordAndUnbrokenWord() {
        val song = load("абвгдежзи", "Am")
        assertEquals(
            listOf(
                SongRow("абвг", false, 0, 0),
                SongRow("дежз", false, 0, 4),
                SongRow("и", false, 0, 8),
                SongRow("A#m", true, 1, 0),
            ),
            SongLayout.rows(song.lines, 4, 1),
        )
    }
}
