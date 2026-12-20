// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.centhis.songbook.reader.LyricLanguage
import ru.centhis.songbook.reader.SongLayout
import ru.centhis.songbook.reader.detectLanguage
import ru.centhis.songbook.reader.songLyrics

class SongLyricsTest {
    @Test fun sourceWordsSurviveTranspositionAndNarrowScreens() {
        val lines = listOf("Am   G", "🎵 Hello Darling", "e|------------|", "Bonjour", "F#m7 C")
        val words = songLyrics(lines)
        assertEquals(listOf("Hello", "Darling", "Bonjour"), words.map { it.text })
        val rows = SongLayout.rows(lines, 5, 2)
        for (word in words) {
            val parts = rows.filter { it.sourceLineIndex == word.line }.joinToString("") { it.text }
            assertEquals(word.text, parts.substring(word.columns))
        }
    }

    @Test fun skipsInstructionsAndPreservesSourceOffsets() {
        val lines = listOf("Каподастр на 3-м ладу", "Вступление: Em G Am C }x4", " Em }x2",
            "Em G/F# G", "Bm С", "B A - 2p. Em - 2p.", "[Chorus]", "Куплет 1: Лети со мной")
        val words = songLyrics(lines)
        assertEquals(listOf("Лети", "со", "мной"), words.map { it.text })
        assertEquals("Лети", lines[words.first().line].substring(words.first().columns))
    }

    @Test fun languageUsesLyricsAndSupportsUnaccentedFrench() {
        fun language(line: String) = detectLanguage(songLyrics(listOf("Am F C G", line)).map { it.text })
        assertEquals(LyricLanguage.RU, language("Вечер над рекой"))
        assertEquals(LyricLanguage.EN, language("Here comes the sun"))
        assertEquals(LyricLanguage.FR, language("Je chante avec toi"))
        assertEquals(LyricLanguage.FR, language("L’été à Paris"))
    }
}
