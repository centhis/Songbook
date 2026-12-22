// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import org.junit.Assert.*
import org.junit.Test

class LyricTempoTest {
    private val score = PerformanceScore(List(180) { "song$it" }, LyricLanguage.EN)
    private val tempo = LyricTempo(score, 0)
    private val vocals = Classification(Sound.SINGING, .9)
    private val guitar = Classification(Sound.INSTRUMENT, .9)
    private fun step(ms: Long, voice: Classification, phrase: String = "") =
        tempo.step(ms, voice, listOf(Hypothesis(phrase, true)))

    private fun start(): PerformanceFrame {
        step(200, vocals)
        step(400, vocals, "song0")
        step(1400, vocals, "song1 song2")
        return step(2400, vocals, "song3 song4")
    }

    @Test fun startupRetainsRecentPartialUntilTwoAcousticConfirmations() {
        val partial = Hypothesis("song0", false)
        val noise = Classification(Sound.NOISE, .7)
        assertNull(tempo.step(200, noise, listOf(partial)).match)
        assertNull(tempo.step(400, vocals, emptyList()).match)
        assertEquals(0, tempo.step(600, vocals, emptyList()).match?.index)
        assertNull(tempo.step(800, vocals, emptyList()).match)
    }

    @Test fun startupDiscardsStaleOrRetractedWords() {
        val noise = Classification(Sound.NOISE, .8)
        tempo.step(200, noise, listOf(Hypothesis("song0", false)))
        tempo.step(1600, noise, listOf(null, Hypothesis("song1", false)))
        tempo.step(1800, vocals, listOf(null, Hypothesis("", false)))
        assertNull(tempo.step(2000, vocals, emptyList()).match)
    }

    @Test fun unchangedPartialIsAvailableOnlyWhenAcousticsConfirmSinging() {
        // Vosk sends a changed partial only once, even if the next frame confirms it.
        val partial = Hypothesis("song0 song1", false)
        assertNull(tempo.step(200, vocals, listOf(partial)).match)
        assertNull(tempo.step(300, null, emptyList()).position)
        val confirmed = tempo.step(400, vocals, emptyList())
        assertEquals(1, confirmed.match?.index)
        assertEquals(0.0, confirmed.msPerSyllable, 0.0)
        assertNull(tempo.step(500, null, emptyList()).match)
    }

    @Test fun aRejectedOnsetCannotLeakIntoTheNextPhrase() {
        step(200, vocals, "song0 song1")
        step(400, guitar, "song2 song3")
        tempo.step(600, vocals, emptyList())
        assertNull(tempo.step(800, vocals, emptyList()).position)
    }

    @Test fun revisedWordsSupersedeTheTentativePartial() {
        step(200, vocals, "song0 song1")
        assertEquals(2, step(400, vocals, "song2").match?.index)
    }

    @Test fun onlyAcousticsCanStartOrResumeAndVoiceLossFreezesAfterTwoSeconds() {
        val waiting = step(100, guitar, "song1 song2 song3")
        assertEquals(Motion.WAITING, waiting.state)
        assertNull(waiting.position)
        val active = start()
        assertEquals(Motion.MOVING, active.state)
        assertEquals(500.0, active.msPerSyllable, 0.001)
        assertEquals(1.0, step(3200, guitar, "song5").gain, 0.0)
        assertEquals(Motion.SLOWING, step(3400, guitar).state)
        assertEquals(.5, step(3900, guitar).gain, .001)
        val paused = step(4400, guitar)
        assertEquals(Motion.PAUSED, paused.state)
        assertEquals(0.0, paused.gain, 0.0)
        val late = step(31000, guitar, "song80 song81 song82")
        assertEquals(paused.predicted, late.predicted, 0.0)
        assertEquals(4, late.position)
        assertEquals(Motion.PAUSED, step(31200, vocals, "song5").state)
        val resumed = step(31400, vocals)
        assertEquals(Motion.MOVING, resumed.state)
        assertEquals(paused.predicted, resumed.predicted, 0.0)
        assertEquals(active.msPerSyllable, resumed.msPerSyllable, 0.0)
        assertEquals(paused.predicted + 2, step(32400, vocals).predicted, .001)
    }

    @Test fun coastingCarriesTheScreenButDoesNotInventSungSyllables() {
        val active = start()
        val breath = step(3100, guitar)
        assertEquals(1.0, breath.gain, 0.0)
        step(3200, vocals)
        val back = step(3400, vocals)
        assertEquals(active.predicted, back.predicted, .001)
        assertEquals(active.predicted + 1, step(3900, vocals).predicted, .001)
    }

    @Test fun noIsolatedWordCanResetTheClockOrRelocateOrCountAcrossChannels() {
        start()
        val next = step(2900, vocals, "song7")
        assertEquals(5.0, next.predicted, .001)
        assertEquals(7, next.position)
        val miss = step(3400, vocals, "song22")
        assertNull(miss.match)
        assertEquals(6.0, miss.predicted, .001)
        val found = step(6600, vocals, "song20 song21 song22")
        assertEquals(22, found.position)
        assertEquals(22.0, found.predicted, .001)
    }

    @Test fun noImplausibleRelocationByDelayedPartial() {
        start()
        assertNull(step(2500, vocals, "song19 song20 song21").match)
        assertNull(step(3400, vocals, "song19 song20 song21").match)
        assertEquals(4, step(3500, guitar).position)
    }

    @Test fun recoveryCountsOnlyActiveSingingAndNeedsReliableEvidence() {
        start()
        for (ms in 2600L..12400L step 200) step(ms, vocals)
        assertEquals(Motion.RECOVERING, step(12600, vocals).state)
        assertEquals(Motion.RECOVERING, step(12800, vocals, "song25").state)
        val recovered = step(13000, vocals, "song25 song26")
        assertEquals(Motion.MOVING, recovered.state)
        assertEquals(6..86, recovered.window)
    }

    @Test fun localFourRowsIncludeChordsSpaceAndRespectCorrectionLimit() {
        val rows = List(6) { PrintedLine(it*2..it*2+1, 500+it*120, 540+it*120) }
        val layout = ScoreLayout(rows, 3000)
        assertEquals(120.0, layout.target(score, 0.0, 500.0, 20, 1000), .001)
        assertEquals(84.0, layout.target(score, 0.0, 500.0, 500, 1000), .001)
        assertEquals(156.0, layout.target(score, 0.0, 500.0, 0, 500), .001)
    }

    @Test fun motorSmoothlyRestartsAndNeverReverses() {
        val active = start()
        val layout = ScoreLayout(listOf(PrintedLine(0..8, 0, 30)), 600)
        val motor = ScrollMotor()
        fun frame(ms: Long, f: PerformanceFrame) = motor.advance(ms, f, layout, score, 800, 1000)
        for (t in 0L..4000L step 20) assertTrue(frame(t, active) >= 0)
        val running = motor.speed
        frame(4020, active.copy(gain = .5, voice = guitar))
        assertEquals(running / 2, motor.speed, .001)
        frame(4040, active.copy(gain = 0.0))
        assertEquals(0, frame(4060, active))
        assertTrue(motor.speed in 0.01..running / 10)
    }

    @Test fun syllablesAndWrappedLines() {
        assertEquals(3, syllables("музыка", LyricLanguage.RU))
        assertEquals(0, syllables("в", LyricLanguage.RU))
        assertEquals(2, syllables("little", LyricLanguage.EN))
        assertEquals(1, syllables("love", LyricLanguage.EN))
        assertEquals(2, syllables("bonjour", LyricLanguage.FR))
        assertEquals(1, syllables("chante", LyricLanguage.FR))
    }
}
