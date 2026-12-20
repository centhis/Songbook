// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.*
import org.junit.Test
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.reader.SongLayout
import ru.centhis.songbook.reader.songLyrics

class ChordWrapTest {
    @Test fun chordAtBreakNeverSplitsOrTurnsIntoLyrics() {
        val lines = listOf("Am     Am", "По полям идёт рассвет")
        for (width in 4..18) for (shift in -2..2) {
            val rows = SongLayout.rows(lines, width, shift)
            val chords = rows.filter { it.sourceLineIndex == 0 }
            assertTrue(chords.all { it.isChord && it.text.length <= width })
            assertEquals(List(2) { Song(lines).chords(shift).single() },
                chords.flatMap { it.text.trim().split(Regex("\\s+")) }.filter(String::isNotEmpty))
            assertEquals(lines[1], rows.filter { !it.isChord }.joinToString("") { it.text })
        }
    }

    @Test fun trailingChordDoesNotLandAboveTheFirstWord() {
        val lines = listOf("Am  F   C     G", "Раз, два, три")
        val rows = SongLayout.rows(lines, 13, 0)
        assertEquals(listOf("Am  F   C   G", lines[1]), rows.map { it.text })
        val packed = SongLayout.rows(listOf("Am F G", "Раз"), 4, 0)
        assertEquals(listOf("Am F", "Раз", "G"), packed.map { it.text })
    }

    @Test fun exactOneCharacterOverflowAndLongChordTail() {
        val lines = listOf("По полям!", "Am      Dm    G", "По полям", "Am     G", "На волне")
        for (shift in -3..3) {
            val rows = SongLayout.rows(lines, 8, shift)
            assertTrue(rows.all { it.text.length <= 8 })
            for (index in listOf(0, 2, 4)) {
                val parts = rows.filter { it.sourceLineIndex == index }
                assertEquals(lines[index], parts.joinToString("") { it.text })
                parts.forEach { assertTrue(lines[index].startsWith(it.text, it.startColumn)) }
            }
            assertEquals(Song(lines).chords(shift), rows.filter { it.isChord }
                .flatMap { it.text.trim().split(Regex("\\s+")) }.filter(String::isNotEmpty).distinct())
        }
    }

    @Test fun recognisesDecorationsWithoutMistakingLyricsForChords() {
        val song = Song(listOf("[Припев] Em   F#m5+   Bm x2", "D7 D Gm Gm5", "А я здесь", "Am I here"))
        assertEquals(listOf("Em", "F#m5+", "Bm", "D7", "D", "Gm", "Gm5"), song.chords(0))
        assertEquals(listOf("А", "я", "здесь", "Am", "I", "here"), songLyrics(song.lines).map { it.text })
    }

    @Test fun actualMeasuredWidthAndSingleOversizeSymbol() {
        val lines = listOf("Am     F#m7-5", "Будет длинный день", "🪕")
        val rows = SongLayout.rows(Song(lines), 30, 0) { it.length <= 5 }
        assertEquals(listOf("Am", "F#m7-5"), rows.filter { it.isChord }.map { it.text.trim() })
        assertEquals(lines[1], rows.filter { it.sourceLineIndex == 1 }.joinToString("") { it.text })
        assertEquals("🪕", SongLayout.rows(listOf("🪕"), 1, 0).single().text)
    }

    @Test fun complexChordsShareOneMeaningAcrossFeatures() {
        val song = Song(listOf("C/G   Am7   F#m7-5  Dsus4", "Hello Am I here", "Am7   C/G"))
        assertEquals(listOf("C/G", "Am7", "F#m7-5", "Dsus4"), song.chords(0))
        assertEquals(listOf("D/A", "Bm7", "G#m7-5", "Esus4"), song.chords(2))
        assertEquals(listOf("Hello", "Am", "I", "here"), songLyrics(song.lines).map { it.text })
    }
}
