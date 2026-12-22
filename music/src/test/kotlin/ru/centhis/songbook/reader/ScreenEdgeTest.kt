// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import org.junit.Assert.*
import org.junit.Test

class ScreenEdgeTest {
    private val score = PerformanceScore(List(48) { "word$it" }, LyricLanguage.EN)
    // Rendered lyric rows separated by chord rows / whitespace. The viewport
    // shows rows 2..7. A source line can span several of these rows.
    private val rows = List(12) { PrintedLine(it*4..it*4+3, 100*it, 100*it+40) }
    private val layout = ScoreLayout(rows, 1200)
    private val motor = ScrollMotor()
    private val active = PerformanceFrame(0, Classification(Sound.SINGING, .9), Motion.MOVING,
        4.0*4, null, null, 0..47, 250.0, 1.0)

    private fun frame(ms: Long, index: Int? = null, first: Int = index ?: 0, scroll: Int = 200,
                      height: Int = 600, rendered: ScoreLayout = layout) {
        val match = index?.let { LyricMatch(it, "", true, first) }
        motor.advance(ms, active.copy(time = ms, match = match), rendered, score, scroll, height)
    }

    private fun settle(start: Long) {
        for (ms in start..start+2450L step 50) frame(ms)
    }

    @Test fun threeDistinctTopWordsOverrideForecastAndCenterReleases() {
        frame(0, 10)
        frame(100, 11)
        frame(200, 11)
        settle(250)
        assertTrue(motor.speed > 70)
        frame(2800, 12)
        val before = motor.speed
        assertTrue(before > 55)
        settle(2850)
        assertEquals(35.0, motor.speed, 2.0)
        frame(5400, 16)
        settle(5450)
        assertTrue(motor.speed > 75)
    }

    @Test fun oneAcceptedThreeWordPhraseCanAccelerateAcrossTwoBottomRows() {
        val match = PerformancePosition(score).step(listOf(Hypothesis("word26 word27 word28", false)),
            0..47, 28.0, 200, 250.0)!!
        assertEquals(26, match.firstIndex)
        frame(0, match.index, match.firstIndex)
        settle(50)
        assertEquals(165.0, motor.speed, 3.0)
        frame(2600, 29, scroll = 500)
        for (ms in 2650L..5000L step 50) frame(ms, scroll = 500)
        assertTrue(motor.speed < 100)
    }

    @Test fun onlyIntersectingLyricRowsCountAndSharedWordsAreNotDuplicated() {
        val wrapped = ScoreLayout(listOf(
            PrintedLine(0..1, 0, 40),
            PrintedLine(2..4, 100, 150),
            PrintedLine(4..6, 270, 320),
            PrintedLine(7..9, 340, 390),
            PrintedLine(10..12, 600, 650),
            PrintedLine(13..15, 780, 800),
            PrintedLine(16..18, 800, 850),
        ), 900)
        // Top and bottom rows are partially clipped. Gaps include chords.
        assertNull(wrapped.edgeOf(0, 120, 680))
        assertEquals(ScreenEdge.TOP, wrapped.edgeOf(2, 120, 680))
        assertEquals(ScreenEdge.TOP, wrapped.edgeOf(6, 120, 680))
        assertNull(wrapped.edgeOf(8, 120, 680))
        assertEquals(ScreenEdge.BOTTOM, wrapped.edgeOf(12, 120, 680))
        assertEquals(ScreenEdge.BOTTOM, wrapped.edgeOf(13, 120, 670))
        assertNull(wrapped.edgeOf(16, 120, 680))
        assertNull(wrapped.edgeOf(7, 270, 380))
        assertNull(wrapped.edgeOf(4, 100, 50))
    }

    @Test fun crossingCenterDoesNotCarryEarlierWordsIntoTheOtherEdge() {
        val tracker = EdgeTracker()
        fun observe(ms: Long, a: Int, b: Int) = tracker.update(
            active.copy(time = ms, match = LyricMatch(b, "", true, a)), layout, 200, 600)
        assertNull(observe(100, 10, 11))
        assertNull(observe(200, 12, 20))
        assertNull(observe(300, 24, 25))
        assertEquals(ScreenEdge.BOTTOM, observe(400, 25, 26))
        assertNull(tracker.update(active.copy(time = 5000), layout, 200, 600))
    }

    @Test fun overlappingPartialsDoNotCountTheSameWordTwice() {
        frame(0, 26)
        frame(100, 27, 26)
        frame(200, 27, 26)
        settle(250)
        assertTrue(motor.speed < 110)
    }

    @Test fun changingLayoutAndPausingClearEvidence() {
        frame(0, 10, 8)
        frame(100, 11, rendered = ScoreLayout(rows, 1200))
        settle(150)
        assertTrue(motor.speed > 70)
        frame(2700, 28, 26)
        motor.advance(2750, active.copy(time = 2750, gain = 0.0, state = Motion.PAUSED), layout, score, 200, 600)
        assertEquals(0.0, motor.speed, 0.0)
        settle(2800)
        assertTrue(motor.speed < 100)
    }
}
