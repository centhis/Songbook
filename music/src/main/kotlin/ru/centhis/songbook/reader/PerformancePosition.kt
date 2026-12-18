package ru.centhis.songbook.reader

/** Reject stale results from either decoder. A return to a previous verse
 * needs a confirmed phrase, never just a delayed partial or an isolated word. */
class PerformancePosition(start: Int) {
    var cursor = start - 1
        private set

    fun update(
        original: Int?,
        filtered: Int?,
        originalConfirmed: Boolean = false,
        filteredConfirmed: Boolean = false,
    ): Int? {
        val next = when {
            original != null && original > cursor -> original
            filtered != null && filtered > cursor && (filteredConfirmed || filtered - cursor <= 12) -> filtered
            original != null && originalConfirmed && original < cursor - 5 -> original
            filtered != null && filteredConfirmed && filtered < cursor - 5 -> filtered
            else -> return null
        }
        cursor = next
        return next
    }
}
