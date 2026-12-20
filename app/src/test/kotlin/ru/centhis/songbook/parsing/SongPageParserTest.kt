// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.data.SearchSongResult

class SongPageParserTest {
    @Test
    fun amDmSearchReturnsRowsInPageOrderWithTheirOriginalLinks() {
        val html = Jsoup.parse(fixture("amdm-search.html"), "https://amdm.ru/search/?q=кино")
        assertEquals(
            listOf(
                SearchSongResult("Кино", "Звезда & солнце", "https://amdm.ru/akkordi/kino/123/"),
                SearchSongResult("Кино", "Кукушка", "//amdm.ru/akkordi/kino/124/"),
                SearchSongResult("Нервы", "Кофе мой друг", "/akkordi/nervy/456/"),
            ),
            SongPageParser.amDmSearch(html),
        )
    }

    @Test
    fun amDmSongPreservesChordSpacingAndResolvesImageLinks() {
        val html = Jsoup.parse(fixture("amdm-song.html"), "https://amdm.ru/akkordi/kino/123/")
        val song = SongPageParser.amDmSong(html)
        assertEquals("Am      C\n  Слова & аккорды\n", song.text)
        assertEquals(
            listOf("https://amdm.ru/chords/Am.gif", "https://cdn.amdm.ru/chords/C.gif"),
            song.chordsSrc,
        )
    }

    @Test
    fun amDmEmptyPageHasNoResultsTextOrChordImages() {
        val html = Jsoup.parse("<main>Нет результатов</main>")
        assertTrue(SongPageParser.amDmSearch(html).isEmpty())
        val song = SongPageParser.amDmSong(html)
        assertNull(song.text)
        assertTrue(song.chordsSrc.isEmpty())
    }

    @Test
    fun fiveLadCatalogKeepsArtistsSeparateFromNestedSongs() {
        assertEquals(
            listOf(
                SearchSongResult("", "Кино", "https://www.5lad.ru/akkordy/kino"),
                SearchSongResult("", "Чайф", "https://www.5lad.ru/akkordy/chaif"),
            ),
            SongPageParser.fiveLadCatalog(fixture("fivelad-artists.html"), artistPage = false),
        )
    }

    @Test
    fun fiveLadArtistPageStartsWithTheParentRow() {
        assertEquals(
            listOf(
                SearchSongResult("", "...", "https://www.5lad.ru"),
                SearchSongResult("", "Звезда", "https://www.5lad.ru/akkordy/kino/zvezda"),
                SearchSongResult("", "Кукушка", "https://www.5lad.ru/akkordy/kino/kukushka"),
            ),
            SongPageParser.fiveLadCatalog(fixture("fivelad-artist.html"), artistPage = true),
        )
        assertEquals(
            listOf(SearchSongResult("", "...", "https://www.5lad.ru")),
            SongPageParser.fiveLadCatalog("", artistPage = true),
        )
    }

    @Test
    fun fiveLadSongPreservesLineBreaksAndChordSpacing() {
        assertEquals(
            "Am   G\nПесня \"Кино\"\n  F    E\n\n",
            SongPageParser.fiveLadSong(fixture("fivelad-song.html")).text,
        )
    }

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/parsing/$name")).readText()
}
