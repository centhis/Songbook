// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import ru.centhis.songbook.data.ParsedSong
import ru.centhis.songbook.data.SearchSongResult

internal object FiveLad {
    const val CATALOG = "https://5lad.info/akkordy/"

    suspend fun catalog(url: String = CATALOG): List<SearchSongResult> = runInterruptible(Dispatchers.IO) {
        SongPageParser.fiveLadCatalog(fetch(url), artistPage = url != CATALOG)
            .ifEmpty { throw IOException("Missing 5Lad catalog") }
    }

    suspend fun song(url: String): ParsedSong = runInterruptible(Dispatchers.IO) {
        val song = SongPageParser.fiveLadSong(fetch(url))
        if (song.text == null) throw IOException("Missing 5Lad song text")
        song
    }

    private fun fetch(url: String): Document {
        require(url.startsWith(CATALOG))
        return Jsoup.connect(url)
            .timeout(15_000)
            .followRedirects(false)
            .get()
    }
}
