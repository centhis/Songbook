package ru.centhis.songbook.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricTempoTest {
    private val tempo = LyricTempo()
    private fun frame(ms: Long) = tempo.advance(ms, 20.0, 1000)
    private fun start() {
        tempo.voice(0)
        tempo.matched(0, 0, 0)
        tempo.matched(2, 1000, 0)
        assertEquals(0.0, frame(1500), 0.0)
        tempo.matched(4, 2000, 0)
        frame(2000)
    }

    @Test fun needsThreeAdvancingMatchesAndIgnoresDuplicatesAndBursts() {
        tempo.voice(0)
        tempo.matched(0, 0, 0)
        tempo.matched(0, 500, 0)
        tempo.matched(10, 510, 0)
        tempo.matched(12, 1510, 0)
        assertEquals(0.0, frame(1700), 0.0)
    }

    @Test fun keepsMovingAcrossLongRecognitionGapsWhileSinging() {
        start()
        var distance = 0.0
        for (ms in 2020L..62000L step 20) {
            if (ms % 500 == 0L) tempo.voice(ms)
            distance += frame(ms)
        }
        assertTrue(distance in 2250.0..2400.0)
    }

    @Test fun ignoresBreathsStopsAfterFiveSecondsAndRampsUpWithoutNewWords() {
        start()
        for (ms in 2020L..4980L step 20) frame(ms)
        assertTrue(frame(4999) > 0.0)
        assertEquals(0.0, frame(5000), 0.0)
        assertEquals(0.0, frame(30000), 0.0)
        tempo.voice(30000)
        val resumed = frame(30020)
        assertTrue(resumed in 0.0001..0.05)
        for (ms in 30040L..33000L step 20) frame(ms)
        assertTrue(frame(33020) in 0.70..0.81)
    }

    @Test fun offCenterMatchesAdjustSpeedGraduallyAndNeverReverse() {
        start()
        for (ms in 2020L..4000L step 20) frame(ms)
        tempo.voice(4000)
        val steady = frame(4020)
        tempo.matched(8, 4020, 490)
        val next = frame(4040)
        assertTrue(next > steady && next - steady < 0.04)
        for (ms in 4060L..5000L step 20) frame(ms)
        val faster = frame(5020)
        assertTrue(faster > next)
        tempo.matched(10, 5020, -490)
        for (ms in 5040L..7000L step 20) assertTrue(frame(ms) in 0.0..faster)
        assertTrue(frame(7020) < steady)
    }

    @Test fun delayedFrameCannotCauseCatchUpJump() {
        start()
        assertTrue(frame(3900) in 0.0..2.0)
        assertEquals(0.0, frame(3900), 0.0)
    }
}
