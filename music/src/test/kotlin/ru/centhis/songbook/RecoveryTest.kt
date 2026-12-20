// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.*
import org.junit.Test
import ru.centhis.songbook.reader.*

class RecoveryTest {
    private val words = "we walk down to the sea and watch three bright stars tonight".split(" ")
    private val track = PerformancePosition(PerformanceScore(words, LyricLanguage.EN))
    private fun accept(text: String, time: Long = 0, predicted: Double = 0.0) =
        track.step(List(3) { Hypothesis(text, true) }, words.indices, predicted, time, 300.0)

    @Test fun remoteFragmentsRequireThreeConsecutiveExactWords() {
        assertNull(accept("three"))
        assertNull(accept("three", 100))
        assertNull(accept("three bright", 200))
        assertEquals(10, accept("three bright stars", 300)?.index)
    }

    @Test fun separateObservationsExtendPathButNotAcrossSilence() {
        assertNull(accept("three"))
        assertNull(accept("bright", 500))
        assertEquals(10, accept("stars", 900)?.index)
        track.reset()
        assertNull(accept("three", 1000))
        assertNull(accept("bright", 6000))
        assertNull(accept("stars", 6400))
    }

    @Test fun shortRevisionsUnknownsAndFuzzyWordsCannotConfirmRelocation() {
        assertNull(accept("three bright"))
        assertNull(accept("three [unk] stars", 20000))
        assertNull(accept("three bright starr", 40000))
        assertNull(accept("we walk", 60000, 11.0))
        assertEquals(2, accept("we walk down", 60100, 11.0)?.index)
    }
}
