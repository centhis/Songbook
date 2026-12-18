package ru.centhis.songbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker
import ru.centhis.songbook.reader.PerformancePosition
import ru.centhis.songbook.reader.lyricWords

class LyricsTrackerTest {
    @Test fun anAlreadySungRefrainCannotBeatTheIdenticalOneAhead() {
        val tracker = tracker("пока горят огни " + "ветер ".repeat(16) + "пока горят огни", 3)
        assertEquals(21, tracker.accept("пока горят огни", true))
    }

    @Test fun timeDistinguishesFirstRefrainFromMissedFirstAndLaterRefrain() {
        val text = "пока горят огни " + "ветер ".repeat(16) + "пока горят огни"
        val early = tracker(text)
        early.expectedWord = 2.0
        assertEquals(2, early.accept("пока горят огни", true))
        early.follow(2)
        assertEquals(2, early.accept("пока горят огни", true))
        val late = tracker(text)
        late.expectedWord = 20.5
        assertEquals(21, late.accept("пока горят огни", true))
        val fragment = tracker(text)
        fragment.expectedWord = 19.5
        assertEquals(19, fragment.accept("пока", false))
        assertEquals(20, fragment.accept("пока горят", false))
    }

    @Test fun timingCannotMoveAnIsolatedWordToAnUnrelatedLine() {
        val tracker = tracker("когда горят огни где светит солнце когда гремит гроза")
        tracker.expectedWord = 6.0
        assertEquals(0, tracker.accept("когда", false))
    }

    @Test fun visibleWindowRestrictsGrammarAndMatchingButKeepsSourceIndices() {
        val words = "hidden phrase outside sunshine morning river beyond another field".split(" ")
        val tracker = LyricsTracker(words).inWindow(3..5, 0)
        assertTrue("sunshine morning river" in tracker.grammar())
        assertTrue(tracker.grammar().none { "hidden" in it || "beyond" in it })
        assertNull(tracker.accept("hidden phrase outside", true))
        assertEquals(5, tracker.accept("sunshine morning river", true))
        val moved = tracker.inWindow(0..2, 5)
        assertEquals(2, moved.accept("hidden phrase outside", true))
        assertNull(moved.inWindow(IntRange.EMPTY, 2).accept("hidden phrase outside", true))
    }

    @Test
    fun wordRangesPreservePunctuationWithinWordsAndUtf16Coordinates() {
        val text = "🎶 L’amour, rock-n-roll — ёлка e\u0301lan. don't!"
        val ranges = lyricWords(text)

        assertEquals(listOf("L’amour", "rock-n-roll", "ёлка", "e\u0301lan", "don't"),
            ranges.map { text.substring(it) })
        assertEquals(3, ranges.first().first)
        assertTrue(lyricWords("… — 🎵 !").isEmpty())
    }

    @Test
    fun cumulativePartialsAndFinalCommitOnlyOnce() {
        val tracker = tracker("hello world the evening shines")

        assertEquals(0, tracker.accept("hello", false))
        assertEquals(1, tracker.accept("hello world", false))
        assertEquals(1, tracker.accept("hello world", true))
        assertEquals(2, tracker.accept("the", false))
        assertEquals(4, tracker.accept("the evening shines", true))
        assertNull(tracker.accept("unrelated shouting", true))
    }

    @Test
    fun shortenedPartialDoesNotAdvanceOrMoveHighlightBack() {
        val tracker = tracker("hello world the evening shines")

        assertEquals(1, tracker.accept("hello world", false))
        assertNull(tracker.accept("hello", false))
        assertEquals(2, tracker.accept("hello world the", true))
        assertEquals(4, tracker.accept("evening shines", true))
    }

    @Test
    fun revisedFinalUsesCurrentHypothesisAsTheNextAnchor() {
        val tracker = tracker("hello world the evening shines")

        assertEquals(2, tracker.accept("hello world the", false))
        assertEquals(1, tracker.accept("hello world", true))
        assertEquals(2, tracker.accept("the", false))
        assertEquals(4, tracker.accept("the evening shines", true))
    }

    @Test
    fun noiseAndRepeatedSungWordsDoNotPreventForwardMatching() {
        val tracker = tracker("we walk beside the river tonight")

        assertNull(tracker.accept("[unk] background sounds", true))
        assertEquals(1, tracker.accept("we walk walk", false))
        assertEquals(4, tracker.accept("we walk walk [unk] the river", true))
        assertEquals(5, tracker.accept("tonight", true))
    }

    @Test
    fun printedRepetitionsAdvanceWhenActuallyExpected() {
        val tracker = tracker("go go go into the night")

        assertEquals(0, tracker.accept("go", false))
        assertEquals(1, tracker.accept("go go", false))
        assertEquals(2, tracker.accept("go go go", true))
        assertEquals(5, tracker.accept("into the night", true))
    }

    @Test
    fun choosesClosestPrintedRefrainAndCanResumeEarlierRefrain() {
        val tracker = tracker(
            "hold me close tonight " +
                "through every storm and all the things we left behind " +
                "hold me close tonight " +
                "candle lights another window waiting quietly far away"
        )

        assertEquals(3, tracker.accept("hold me close tonight", true))
        assertEquals(13, tracker.accept("through every storm and all the things we left behind", true))
        assertEquals(17, tracker.accept("hold me close tonight", true))
        assertEquals(25, tracker.accept("candle lights another window waiting quietly far away", true))
        assertEquals(17, tracker.accept("hold me close tonight", true))
    }

    @Test
    fun distantMatchRequiresStrongEvidenceAndCanSkipASection() {
        val tracker = tracker(
            "one little bird sits on the branch and sings across the valley " +
                "while our summer winds carry music beyond mountains"
        )

        assertNull(tracker.accept("mountains", true))
        assertNull(tracker.accept("carry music", true))
        assertEquals(17, tracker.accept("summer winds carry music", true))
        assertEquals(19, tracker.accept("beyond mountains", true))
    }

    @Test
    fun recognisesAnImmediatelyRepeatedRefrainWithEnoughContext() {
        val tracker = tracker("hold me close tonight tomorrow waits")

        assertEquals(3, tracker.accept("hold me close tonight", true))
        assertNull(tracker.accept("hold me", false))
        assertEquals(2, tracker.accept("hold me close", false))
        assertEquals(3, tracker.accept("hold me close tonight", true))
        assertEquals(5, tracker.accept("tomorrow waits", true))
    }

    @Test
    fun handlesElongationAndOneLetterRecognitionErrors() {
        val tracker = tracker("amazing love returns tonight")

        assertEquals(1, tracker.accept("amazin loooove", false))
        assertEquals(3, tracker.accept("amazin loooove returns tonigh", true))
    }

    @Test
    fun matchesRussianAndFrenchWordsWithDifferentCaseAndDiacritics() {
        val russian = tracker("Ёлка шумит над рекою")
        val french = tracker("L’amour éclaire le cœur")

        assertEquals(3, russian.accept("елка ШУМИТ над рекою", true))
        assertEquals(1, french.accept("l amour eclaire", false))
        assertEquals(3, french.accept("l'amour éclaire le coeur", true))
    }

    @Test
    fun compoundsAndContractionsRetainPrintedWordIndices() {
        val tracker = tracker("don't stop rock-n-roll")

        assertEquals(0, tracker.accept("don't", false))
        assertEquals(2, tracker.accept("don't stop rock n roll", true))
    }

    @Test
    fun startsAtProvidedWordAndOffersWholeSongGrammar() {
        val tracker = tracker("start of song far away next verse begins here", 5)

        assertTrue(tracker.grammar().containsAll(listOf("[unk]", "start", "start of song", "next verse begins here")))
        assertEquals(5, tracker.accept("next", false))
        assertEquals(8, tracker.accept("next verse begins here", true))
    }

    @Test
    fun emptySongAndEmptyHypothesesAreSafe() {
        val empty = LyricsTracker(emptyList())
        assertEquals(listOf("[unk]"), empty.grammar())
        assertNull(empty.accept("hello", true))

        val tracker = tracker("hello world")
        assertNull(tracker.accept("", false))
        assertEquals(0, tracker.accept("hello", false))
        assertEquals(0, tracker.accept("", true))
        assertEquals(1, tracker.accept("world", true))
    }

    @Test fun distantPartialCannotFlashAnotherVerse() {
        val tracker = tracker("near the sea " + "away ".repeat(15) + "the day ends")
        assertEquals(0, tracker.accept("near", true))
        assertNull(tracker.accept("the day ends", false))
        assertEquals(1, tracker.accept("the", true))
        assertEquals(20, tracker.accept("the day ends", true))
    }

    @Test fun filteredStreamFillsGapsWithoutPullingBackOrJumpingAhead() {
        val position = PerformancePosition(2)
        assertEquals(3, position.update(3, 4))
        assertEquals(5, position.update(null, 5))
        assertNull(position.update(4, 3))
        assertNull(position.update(null, 50))
        assertEquals(25, position.update(25, null))
        assertNull(position.update(3, null))
        assertEquals(3, position.update(3, null, originalConfirmed = true))
        assertEquals(91, position.update(null, 91, filteredConfirmed = true))
    }

    @Test fun expectedWordsAdvanceIndependentlyInEachStream() {
        val primary = tracker("morning rain " + "sky ".repeat(14) + "sunshine")
        val second = primary.independentTracker()
        assertEquals(1, second.accept("morning rain", true))
        assertTrue("sunshine" in second.expectedVocabulary())
        assertTrue("morning" in primary.expectedVocabulary())
    }

    private fun tracker(lyrics: String, startIndex: Int = 0): LyricsTracker =
        LyricsTracker(lyricWords(lyrics).map { lyrics.substring(it) }, startIndex)
}
