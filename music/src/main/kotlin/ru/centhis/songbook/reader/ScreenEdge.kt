// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import ru.centhis.songbook.reader.ScrollConfig as C

internal enum class ScreenEdge(val factor: Double) {
    TOP(1 - C.edgeCorrection), BOTTOM(1 + C.edgeCorrection)
}

/** Only lyric rows intersecting the actual ScrollView count, including wrapped rows. */
internal fun ScoreLayout.edgeOf(word: Int, scroll: Int, height: Int): ScreenEdge? {
    if (height <= 0) return null
    val first = lines.indexOfFirst { it.bottom > scroll }
    if (first < 0) return null
    var row = -1
    var end = first
    while (end < lines.size && lines[end].top < scroll + height) {
        if (row < 0 && word in lines[end].words) row = end
        end++
    }
    if (row < 0) return null
    val above = row - first
    val below = end - row - 1
    // With fewer than four rows, ties are neutral.
    return when {
        above < C.edgeRows && above < below -> ScreenEdge.TOP
        below < C.edgeRows && below < above -> ScreenEdge.BOTTOM
        else -> null
    }
}

/** Accumulate accepted word positions, never display frames or repeated Vosk revisions. */
internal class EdgeTracker {
    private var layout: ScoreLayout? = null
    private var height = 0
    private var lastTime = -1L
    private var lastWord = -1
    private var lastHit = 0L
    private var edge: ScreenEdge? = null
    private var count = 0

    private fun clear() {
        count = 0
        edge = null
    }

    fun update(frame: PerformanceFrame, rendered: ScoreLayout, scroll: Int, viewport: Int): ScreenEdge? {
        if (layout !== rendered || height != viewport || frame.gain == 0.0) {
            layout = rendered
            height = viewport
            lastWord = -1
            clear()
        }
        if (frame.time != lastTime) {
            lastTime = frame.time
            if (frame.time - lastHit > C.edgeHoldMs ||
                (edge != null && rendered.edgeOf(lastWord, scroll, viewport) != edge)) clear()
            val match = frame.match
            if (match != null && frame.gain > 0.0) {
                if (match.index < lastWord) {
                    clear()
                    lastWord = -1
                }
                for (word in maxOf(match.firstIndex, lastWord + 1)..match.index) {
                    val here = rendered.edgeOf(word, scroll, viewport)
                    if (here != edge) clear()
                    if (here != null) {
                        edge = here
                        count++
                        lastHit = frame.time
                    }
                }
                lastWord = match.index
            }
        }
        return edge.takeIf { count >= C.edgeWords }
    }
}
