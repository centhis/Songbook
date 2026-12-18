package ru.centhis.songbook.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricTempoTest {
    // Gaps in the source line numbers stand for chord or blank lines.
    private val words = listOf(0, 3, 8, 10, 13, 14, 20).flatMap { line ->
        List(3) { word -> LyricWord("word", line, (word * 5)..(word * 5 + 3)) }
    }

    @Test fun learnsFromSparseMatchesAndProjectsFractionalWordPositions() {
        val tempo = LyricTempo(words)
        assertNull(tempo.projected(100))
        tempo.matched(0, 100)
        tempo.matched(2, 1_100)
        assertNull(tempo.projected(1_500))
        tempo.matched(5, 2_600)
        assertNull(tempo.projected(2_900))
        assertEquals(5.5, tempo.projected(3_200)!!, 0.001)
        assertEquals(6.5, tempo.projected(3_700)!!, 0.001)
    }

    @Test fun stopsAtTwoAdditionalSungLinesEvenDuringSilence() {
        val tempo = LyricTempo(words)
        tempo.matched(0, 0)
        tempo.matched(1, 500)
        tempo.matched(2, 1_000)
        assertEquals(8.0, tempo.projected(10_000)!!, 0.001)
        assertEquals(8.0, tempo.projected(60_000)!!, 0.001)
    }

    @Test fun ignoresRepeatedAndSimultaneousMatchesWhenMeasuringPace() {
        val tempo = LyricTempo(words)
        tempo.matched(0, 0)
        tempo.matched(0, 250)
        tempo.matched(1, 500)
        tempo.matched(3, 500)
        assertNull(tempo.projected(900))
        tempo.matched(4, 1_000)
        assertEquals(4.5, tempo.projected(1_600)!!, 0.001)
        tempo.matched(4, 1_650)
        assertEquals(5.0, tempo.projected(1_850)!!, 0.001)
    }

    @Test fun ignoresIsolatedTempoOutliersAndInstantLeaps() {
        val tempo = LyricTempo(words)
        tempo.matched(0, 0)
        tempo.matched(1, 500)
        tempo.matched(2, 1_000)
        tempo.matched(3, 2_700)
        assertEquals(3.5, tempo.projected(3_300)!!, 0.001)
        tempo.matched(6, 3_350)
        assertEquals(6.5, tempo.projected(3_950)!!, 0.001)
    }

    @Test fun learnsSustainedChangeOfPace() {
        val tempo = LyricTempo(words)
        tempo.matched(0, 0)
        tempo.matched(1, 500)
        tempo.matched(2, 1_000)
        tempo.matched(3, 2_500)
        tempo.matched(4, 4_000)
        assertEquals(4.5, tempo.projected(5_100)!!, 0.001)
    }

    @Test fun resetsAfterRelocationAndLongGaps() {
        val tempo = LyricTempo(words)
        tempo.matched(0, 0)
        tempo.matched(1, 500)
        tempo.matched(2, 1_000)
        tempo.matched(12, 6_000)
        assertNull(tempo.projected(8_000))
        tempo.matched(13, 6_500)
        tempo.matched(14, 7_000)
        assertEquals(14.5, tempo.projected(7_600)!!, 0.001)
        tempo.matched(15, 20_000)
        assertNull(tempo.projected(21_000))
        tempo.matched(16, 20_500)
        tempo.matched(17, 21_000)
        assertEquals(17.5, tempo.projected(21_600)!!, 0.001)
        tempo.matched(1, 22_000)
        assertNull(tempo.projected(23_000))
    }

    @Test fun resetsOnClockRestartAndAtTheEndNeverProjectsOutsideTheWords() {
        val tempo = LyricTempo(words)
        tempo.matched(17, 1_000)
        tempo.matched(18, 1_500)
        tempo.matched(19, 2_000)
        assertEquals(20.0, tempo.projected(8_000)!!, 0.001)
        tempo.matched(20, 8_500)
        assertNull(tempo.projected(9_000))
        tempo.matched(0, 0)
        assertNull(tempo.projected(10_000))
        assertNull(LyricTempo(emptyList()).projected(10_000))
    }
}
