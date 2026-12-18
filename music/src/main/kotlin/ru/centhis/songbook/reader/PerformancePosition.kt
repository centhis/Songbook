package ru.centhis.songbook.reader

/** Both recognizers see the same performance. Their partial results can arrive out of order. */
class PerformancePosition(start: Int) {
    private var cursor = start - 1
    private var lastOriginal = cursor

    fun update(original: Int?, filtered: Int?): Int? {
        // The original stream can relocate to a repeated passage. The filtered
        // stream only fills gaps nearby, and must not drag the reader back.
        val repeatedSection = original != null && original < lastOriginal - 5
        if (original != null) lastOriginal = original
        val next = when {
            original != null && repeatedSection -> original
            original != null && original > cursor -> original
            filtered != null && filtered in (cursor + 1)..(cursor + 12) -> filtered
            else -> return null
        }
        cursor = next
        return next
    }
}
