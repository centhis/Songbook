// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import ru.centhis.songbook.data.ParsedSong
import ru.centhis.songbook.data.SearchSongResult
import java.net.URLEncoder

internal object AmDm {
    suspend fun search(query: String): List<SearchSongResult> = runInterruptible(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        SongPageParser.amDmSearch(fetchPage("https://amdm.ru/search/?q=$encoded"))
    }

    suspend fun song(url: String): ParsedSong = runInterruptible(Dispatchers.IO) {
        SongPageParser.amDmSong(fetchPage(url))
    }

    private fun fetchPage(url: String): Document =
        Jsoup.connect(url)
            .userAgent("Chrome/4.0.249.0 Safari/532.5")
            .referrer("http://www.google.com")
            .get()
}
