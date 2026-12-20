// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import org.jsoup.nodes.Document
import ru.centhis.songbook.data.ParsedSong
import ru.centhis.songbook.data.SearchSongResult

internal object SongPageParser {
    fun amDmSearch(document: Document): List<SearchSongResult> =
        document.select("td.artist_name").map { row ->
            val artist = row.child(0)
            val song = row.child(1)
            SearchSongResult(artist.text(), song.text(), song.attr("href"))
        }

    fun amDmSong(document: Document): ParsedSong = ParsedSong(
        text = document.selectFirst("div.b-podbor__text")?.wholeText(),
    )

    fun fiveLadCatalog(document: Document, artistPage: Boolean): List<SearchSongResult> {
        val selector = if (artistPage) "li.level2 > a[href]" else ".artists-list-wrapper li > a[href]"
        val parent = if (artistPage) document.location().trimEnd('/') + "/" else FiveLad.CATALOG
        val items = document.select(selector).mapNotNull { link ->
            // Only direct children belong here. The index also links to another site's catalog.
            val href = link.absUrl("href").substringBefore('#').substringBefore('?')
            if (!href.startsWith(FiveLad.CATALOG) || !href.startsWith(parent)) return@mapNotNull null
            val slug = href.removePrefix(parent).removeSuffix("/")
            val name = link.text()
            if (slug.isBlank() || '/' in slug || name.isBlank()) return@mapNotNull null
            SearchSongResult("", name, href)
        }.distinctBy { it.href }

        if (!artistPage || items.isEmpty()) return items
        return listOf(SearchSongResult("", "...", FiveLad.CATALOG)) + items
    }

    fun fiveLadSong(document: Document): ParsedSong = ParsedSong(
        document.selectFirst(".textofsong pre")?.wholeText()?.replace('\u00a0', ' ')?.takeIf { it.isNotBlank() }
    )
}
