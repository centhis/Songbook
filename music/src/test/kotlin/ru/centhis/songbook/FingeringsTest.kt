// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.*
import org.junit.Test
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.util.Fingerings
import ru.centhis.songbook.util.Instrument

class FingeringsTest {
    @Test fun notationDependsOnTheWholeSongIncludingSlashBass() {
        val german = Song(listOf("B Bb Hm", "words", "C/H"))
        assertEquals(listOf(10, 10, 11, 0), german.symbols(0).map { it.root })
        assertEquals(listOf("H", "Hm", "Cm", "C#/C"), Song(listOf("B Bm Hm C/H")).chords(1))
        assertEquals(10, Song(listOf("B", "C/H")).symbols(0).first().root)
        assertEquals(11, Song(listOf("B", "Hello")).symbols(0).first().root)
    }

    @Test fun familiarOpenAndBarreShapesFirst() {
        val chords = Song(listOf("Am C G F")).symbols(0)
        fun first(instrument: Instrument) = chords.map { Fingerings.forChord(it, instrument).first().id }
        assertEquals(listOf("-1,0,2,2,1,0", "-1,3,2,0,1,0", "3,2,0,0,0,3", "1,3,3,2,1,1"), first(Instrument.GUITAR))
        assertEquals(listOf("2,0,0,0", "0,0,0,3", "0,2,3,2", "2,0,1,0"), first(Instrument.UKULELE))
        assertEquals(listOf(0..5), Fingerings.forChord(chords.last(), Instrument.GUITAR).first().barres.filter { it.first == 0 })
    }

    @Test fun generatedShapesCoverChordTonesAndRespectActualLowestPitch() {
        val song = Song(listOf("C C/G C/E Am F# G7 Am7 B Hm Dsus4 Cdim7"))
        for (instrument in Instrument.entries) for (chord in song.symbols(0)) {
            val shapes = Fingerings.forChord(chord, instrument)
            assertTrue("$instrument $chord", shapes.size >= 2)
            assertEquals(shapes.size, shapes.distinctBy { it.id }.size)
            shapes.forEach { shape ->
                assertTrue(shape.fingers <= 4)
                val notes = instrument.tuning.zip(shape.frets).filter { it.second >= 0 }.map { it.first + it.second }
                assertEquals(chord.intervals.toSet(), notes.map { (it - chord.root).mod(12) }.toSet())
                chord.bass?.let { assertEquals(it, notes.min() % 12) }
            }
        }
    }
}
