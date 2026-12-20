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
    fun amDmSongPreservesChordSpacing() {
        val html = Jsoup.parse(fixture("amdm-song.html"), "https://amdm.ru/akkordi/kino/123/")
        val song = SongPageParser.amDmSong(html)
        assertEquals("Am      C\n  Слова & аккорды\n", song.text)
    }

    @Test
    fun amDmEmptyPageHasNoResultsText() {
        val html = Jsoup.parse("<main>Нет результатов</main>")
        assertTrue(SongPageParser.amDmSearch(html).isEmpty())
        val song = SongPageParser.amDmSong(html)
        assertNull(song.text)
    }

    @Test
    fun fiveLadCatalogKeepsOnlyDistinctLocalArtists() {
        assertEquals(
            listOf(
                SearchSongResult("", "Кино (В. Цой)", "https://5lad.info/akkordy/kino/"),
                SearchSongResult("", "Чайф", "https://5lad.info/akkordy/chaif/"),
            ),
            SongPageParser.fiveLadCatalog(
                Jsoup.parse(fixture("fivelad-artists.html"), "https://5lad.info/akkordy/"),
                artistPage = false,
            ),
        )
    }

    @Test
    fun fiveLadArtistPageStartsWithTheParentRow() {
        assertEquals(
            listOf(
                SearchSongResult("", "...", "https://5lad.info/akkordy/"),
                SearchSongResult("", "Звезда", "https://5lad.info/akkordy/kino/zvezda"),
                SearchSongResult("", "Кукушка", "https://5lad.info/akkordy/kino/kukushka"),
            ),
            SongPageParser.fiveLadCatalog(
                Jsoup.parse(fixture("fivelad-artist.html"), "https://5lad.info/akkordy/kino/"),
                artistPage = true,
            ),
        )
    }

    @Test fun fiveLadRejectsUnexpectedMarkupInsteadOfImportingAnErrorPage() {
        val page = Jsoup.parse("<h1>Нет данных</h1><pre>Посторонний текст</pre>", "https://5lad.info/akkordy/")
        assertTrue(SongPageParser.fiveLadCatalog(page, artistPage = false).isEmpty())
        assertTrue(SongPageParser.fiveLadCatalog(page, artistPage = true).isEmpty())
        assertNull(SongPageParser.fiveLadSong(page).text)
        assertNull(SongPageParser.fiveLadSong(Jsoup.parse("<div class=textofsong><pre> </pre></div>")).text)
    }

    @Test
    fun fiveLadSongPreservesLineBreaksAndChordSpacing() {
        assertEquals(
            "Am   G\nПесня \"Кино\"\n  F    E\n\n",
            SongPageParser.fiveLadSong(Jsoup.parse(fixture("fivelad-song.html"))).text,
        )
    }

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/parsing/$name")).readText()
}
