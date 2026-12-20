// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import ru.centhis.songbook.data.ParsedSong
import ru.centhis.songbook.data.SearchSongResult

internal object SongPageParser {
    const val FIVE_LAD_ROOT = "https://www.5lad.ru"

    fun amDmSearch(document: Document): List<SearchSongResult> =
        document.select("td.artist_name").map { row ->
            val artist = row.child(0)
            val song = row.child(1)
            SearchSongResult(artist.text(), song.text(), song.attr("href"))
        }

    fun amDmSong(document: Document): ParsedSong = ParsedSong(
        text = document.selectFirst("div.b-podbor__text")?.wholeText(),
        chordsSrc = document.select("div#song_chords img").map { it.absUrl("src") },
    )

    fun fiveLadCatalog(html: String, artistPage: Boolean): List<SearchSongResult> = buildList {
        if (artistPage) add(SearchSongResult("", "...", FIVE_LAD_ROOT))
        val selector = if (artistPage) "li.level2" else "li.level1"
        for (row in Jsoup.parse(html).select(selector)) {
            val link = row.child(0)
            add(SearchSongResult("", link.child(0).text(), FIVE_LAD_ROOT + link.attr("href")))
        }
    }

    fun fiveLadSong(html: String): ParsedSong =
        ParsedSong(Jsoup.parse(html).firstElementChild()?.wholeText())
}
