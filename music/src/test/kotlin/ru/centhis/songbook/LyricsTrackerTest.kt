// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.*
import org.junit.Test
import ru.centhis.songbook.reader.*

class LyricsTrackerTest {
    @Test fun wordRangesPreservePunctuationWithinWordsAndUtf16Coordinates() {
        val text = "🎶 L’amour, rock-n-roll — ёлка e\u0301lan. don't!"
        val ranges = lyricWords(text)
        assertEquals(listOf("L’amour", "rock-n-roll", "ёлка", "e\u0301lan", "don't"), ranges.map { text.substring(it) })
        assertEquals(3, ranges.first().first)
        assertTrue(lyricWords("… — 🎵 !").isEmpty())
    }

    @Test fun grammarUsesOnlyWindowAndIncludesContractions() {
        val words = "outside don't stop rock-n-roll outside".split(" ")
        val grammar = SongVocabulary(words, 1..3).grammar()
        assertTrue(grammar.containsAll(listOf("[unk]", "don't", "don t", "rock n roll", "don't stop")))
        assertFalse(grammar.any { "outside" in it })
        assertEquals(listOf("[unk]"), SongVocabulary(emptyList(), IntRange.EMPTY).grammar())
    }

    @Test fun windowMovesOnlyInTwentyWordStepsAndDoublesAfterActiveTimeout() {
        val search = RecognitionWindow(400, 70)
        assertEquals(50..130, search.range)
        search.update(89, 10_000)
        assertEquals(50..130, search.range)
        search.update(90, 0)
        assertEquals(70..150, search.range)
        search.update(91, 10_001)
        assertEquals(51..211, search.range)
        search.update(91, 0)
        assertEquals(71..151, search.range)
        search.update(3, 0)
        assertEquals(0..63, search.range)
        search.update(397, 11000)
        assertEquals(357..400, search.range)
    }

    @Test fun exactSequenceBeatsFirstChannelInAnyOrder() {
        val score = PerformanceScore("near old tree new bright stars".split(" "), LyricLanguage.EN)
        val observations = listOf(Hypothesis("near", true), Hypothesis("new bright stars", false))
        for (input in listOf(observations, observations.reversed())) {
            val tracker = PerformancePosition(score)
            val match = tracker.step(input, score.words.indices, 2.0, 200, 300.0)!!
            assertEquals(5, match.index)
            assertTrue(match.confirmed)
            assertEquals("new bright stars", match.phrase)
        }
    }

    @Test fun keepsThreeDistinctPathsAndPrefersTheTimedRefrain() {
        val score = PerformanceScore("one two three ".repeat(5).trim().split(" "), LyricLanguage.EN)
        val tracker = PerformancePosition(score)
        assertEquals(8, tracker.step(listOf(Hypothesis("one two three", true)),
            score.words.indices, 8.0, 0, 300.0)?.index)
        assertEquals(3, tracker.candidates.toSet().size)
    }

    @Test fun accentedCompoundsAndElongatedVowels() {
        for ((written, spoken) in listOf("Ёлка шумит" to "елка шумит", "L’amour éclaire" to "l amour eclaire",
            "don't rock-n-roll" to "don t rock n roll", "amazing love" to "amazin looove")) {
            val score = PerformanceScore(written.split(" "), LyricLanguage.EN)
            assertEquals(1, PerformancePosition(score).step(listOf(Hypothesis(spoken, true)),
                0..1, 0.0, 0, 300.0)?.index)
        }
    }
}
