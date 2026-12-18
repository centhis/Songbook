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
        for (ms in 2020L..6980L step 20) frame(ms)
        assertTrue(frame(6999) > 0.0)
        assertEquals(0.0, frame(7000), 0.0)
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

    @Test fun consistentLyricsCanStartAndSustainMotionWhenGuitarMasksTheVoice() {
        tempo.matched(1, 100, 0)
        assertTrue(!tempo.active(100))
        tempo.matched(3, 1100, 0)
        assertEquals(0.0, frame(1200), 0.0)
        tempo.matched(5, 2100, 0)
        assertTrue(frame(2200) > 0)
        tempo.matched(10, 5100, 0)
        assertTrue(frame(9000) > 0)
        assertEquals(0.0, frame(10100), 0.0)
        tempo.matched(14, 10200, 0)
        assertTrue(frame(10300) > 0.0)
    }

    @Test fun weakEvidenceOnlySustainsAnEstablishedPerformance() {
        for (ms in 0L..10000L step 200) tempo.possibleVoice(ms)
        assertTrue(!tempo.active(10000))
        tempo.matched(0, 10100, 0)
        tempo.matched(2, 11100, 0)
        tempo.matched(4, 12100, 0)
        for (ms in 13000L..24000L step 1000) tempo.possibleVoice(ms)
        assertTrue(frame(24100) > 0)
        tempo.possibleVoice(28000)
        assertEquals(0.0, frame(29000), 0.0)
        tempo.possibleVoice(30000)
        tempo.possibleVoice(31000)
        assertEquals(0.0, frame(31000), 0.0)
        tempo.voice(32000)
        assertTrue(frame(32020) > 0)
    }

    @Test fun alternatingScreenEdgesCannotWhipTheSpeedAround() {
        start()
        for (ms in 2020L..8000L step 20) {
            if (ms % 500L == 0L) tempo.voice(ms)
            frame(ms)
        }
        var previous = frame(8020)
        for (ms in 8040L..30000L step 20) {
            if (ms % 1000L == 0L) {
                val bottom = ms % 4000 < 2000
                tempo.matched((ms / 500).toInt(), ms, if (bottom) 480 else -480)
                tempo.voice(ms)
            }
            val distance = frame(ms)
            // The old symmetric cap prevented braking before the line left
            // the screen. Still constrain every acceleration and brake frame.
            val maxChange = if (tempo.braking) previous * 0.13 else maxOf(previous, 0.58) * 0.0031
            assertTrue("Sudden speed change at $ms", kotlin.math.abs(distance - previous) <= maxChange)
            if (tempo.braking) assertTrue(distance < previous)
            previous = distance
        }
    }

    @Test fun firstMatchAfterBreakResumesWithoutIncludingTheBreakInTempo() {
        start()
        assertEquals(0.0, frame(15000), 0.0)
        tempo.matched(16, 16000, 0)
        assertTrue(frame(16020) in 0.0001..0.05)
        for (ms in 16040L..20000L step 20) frame(ms)
        assertTrue(frame(20020) in 0.76..0.81)
    }

    @Test fun silenceAndIsolatedWeakSoundsCannotRestartTheSong() {
        start()
        assertEquals(0.0, frame(7000), 0.0)
        tempo.possibleVoice(10000)
        tempo.possibleVoice(10100)
        assertEquals(0.0, frame(11000), 0.0)
        tempo.possibleVoice(15000)
        assertEquals(0.0, frame(15020), 0.0)
    }

    @Test fun instrumentalTimeIsNotCountedEvenWhenOnlyWeakVocalsResumeTheSong() {
        start()
        tempo.voice(4000)
        assertEquals(8.0, tempo.expectedWord(4000)!!, 0.01)
        assertEquals(8.0, tempo.expectedWord(60000)!!, 0.01)
        tempo.possibleVoice(61000)
        tempo.possibleVoice(61800)
        assertTrue(!tempo.active(61800))
        tempo.possibleVoice(62600)
        assertTrue(tempo.active(62600))
        assertEquals(8.0, tempo.expectedWord(62600)!!, 0.01)
        assertTrue(frame(62620) in 0.0001..0.05)
        assertEquals(10.0, tempo.expectedWord(63600)!!, 0.01)
    }

    @Test fun fastStartDoesNotCarrySlowlySungLineOffTheTop() {
        // Three quick matches imply 100 px/s. The next line takes six seconds.
        tempo.voice(0)
        tempo.matched(0, 0, 0)
        tempo.matched(2, 400, 0)
        tempo.matched(4, 800, 0)
        for (ms in 820L..4000L step 20) frame(ms)
        var distance = 0.0
        for (ms in 4020L..10000L step 20) {
            if (ms % 1000L == 20L) {
                tempo.matched(20 + ((ms - 4020) / 1000).toInt(), ms, -420 - distance.toInt())
            }
            distance += frame(ms)
        }
        assertTrue("Line moved $distance px with 80 px left", distance in 0.0..70.0)
        tempo.matched(26, 10020, 0)
        for (ms in 10040L..14000L step 20) frame(ms)
        assertTrue("Speed did not recover", frame(14020) > 0.2)
    }

    @Test fun measuredRowTopWinsOverEstimatedCenterAndReleasesOnRecognitionGap() {
        start()
        for (ms in 2020L..6000L step 20) frame(ms)
        tempo.matched(12, 6000, -410)
        var distance = 0.0
        for (ms in 6020L..8500L step 20) {
            distance += tempo.advance(ms, 20.0, 1000, 36 - distance.toInt())
        }
        assertTrue("The rendered row must remain visible", distance in 0.0..35.9)
        for (ms in 8520L..22000L step 20) {
            if (ms % 500L == 0L) tempo.voice(ms)
            tempo.advance(ms, 20.0, 1000, -100)
        }
        assertTrue("A stale mark must not stall the song", frame(22020) > 0.6)
    }

    @Test fun delayedFrameCannotCauseCatchUpJump() {
        start()
        assertTrue(frame(3900) in 0.0..2.0)
        assertEquals(0.0, frame(3900), 0.0)
    }
}
