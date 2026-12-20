// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

internal data class SearchText(val text: String, val highlights: List<IntRange>)

internal data class SongHit(
    val song: Item,
    val title: SearchText,
    val artist: SearchText,
    val excerpt: SearchText?,
)

internal class SearchEntry(val artist: String, val song: Item, versions: List<String>) {
    val lyrics = versions.joinToString("\n")
    val foldedArtist = artist.foldForSearch()
    val foldedTitle = song.name.foldForSearch()
    val foldedLyrics = lyrics.foldForSearch()
}

// Keep UTF-16 offsets aligned with Android spans, including text before an emoji.
private fun String.foldForSearch() = buildString(length) {
    for (c in this@foldForSearch) append(if (c == 'ё' || c == 'Ё') 'е' else c.lowercaseChar())
}

internal class LibraryQuery(input: String) {
    private val terms = input.foldForSearch().split(whitespace).filter { it.isNotEmpty() }.distinct()
    val empty get() = terms.isEmpty()

    fun find(entries: List<SearchEntry>): List<SongHit> {
        if (empty) return emptyList()
        return entries.mapNotNull { entry ->
            val missing = terms.filterNot { it in entry.foldedTitle || it in entry.foldedArtist }
            if (!missing.all { it in entry.foldedLyrics }) return@mapNotNull null
            val hit = SongHit(
                entry.song,
                highlight(entry.song.name, entry.foldedTitle),
                highlight(entry.artist, entry.foldedArtist),
                excerpt(entry, missing.ifEmpty { terms }),
            )
            val rank = when {
                terms.all { it in entry.foldedTitle } -> 0
                missing.isEmpty() -> 1
                else -> 2
            }
            rank to hit
        }.sortedWith(compareBy<Pair<Int, SongHit>> { it.first }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.title.text }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.artist.text }
        ).map { it.second }
    }

    private fun excerpt(entry: SearchEntry, words: List<String>): SearchText? {
        val index = words.map { entry.foldedLyrics.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
        val text = entry.lyrics
        val lineStart = text.lastIndexOf('\n', index) + 1
        val lineEnd = text.indexOf('\n', index).takeIf { it >= 0 } ?: text.length
        var start = maxOf(lineStart, index - 18)
        var end = minOf(lineEnd, start + 90)
        if (text[start].isLowSurrogate() && start > 0) start--
        if (end < text.length && text[end].isLowSurrogate()) end--
        val line = buildString {
            if (start > lineStart) append('…')
            append(text.substring(start, end).trim())
            if (end < lineEnd) append('…')
        }
        return highlight(line, line.foldForSearch())
    }

    private fun highlight(text: String, folded: String): SearchText {
        val ranges = buildList {
            for (term in terms) {
                var start = folded.indexOf(term)
                while (start >= 0) {
                    add(start until start + term.length)
                    start = folded.indexOf(term, start + term.length)
                }
            }
        }
        return SearchText(text, ranges)
    }

    private companion object {
        val whitespace = Regex("""[\s\p{Z}]+""")
    }
}
