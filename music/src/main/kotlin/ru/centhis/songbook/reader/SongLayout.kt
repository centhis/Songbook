// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import ru.centhis.songbook.util.ChordNotation

/** Source coordinates are zero-based and refer to the line before transposition. */
data class SongRow(val text: String, val isChord: Boolean, val sourceLineIndex: Int, val startColumn: Int)

object SongLayout {
    fun rows(lines: List<String>, columns: Int, semitones: Int): List<SongRow> {
        val width = columns.coerceAtLeast(1)
        val result = mutableListOf<SongRow>()

        fun appendRow(line: String, sourceLine: Int, startColumn: Int) {
            val source = lines[sourceLine]
            val isChord = !ChordNotation.isTabLine(source) && ChordNotation.isChordLine(source) &&
                ChordNotation.isChordLine(line)
            val text = if (isChord) ChordNotation.transposeLine(line, semitones) else line
            result += SongRow(text, isChord, sourceLine, startColumn)
        }

        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val next = lines.getOrNull(index + 1)
            val isTab = ChordNotation.isTabLine(line)
            if (!isTab && ChordNotation.isChordLine(line)) {
                if (next != null && next.length - 1 > width && !ChordNotation.isTabLine(next)) {
                    val fragments = wrap(next, width)
                    for ((fragmentIndex, fragment) in fragments.withIndex()) {
                        val chordStart = fragment.first.coerceAtMost(line.length)
                        val last = fragmentIndex == fragments.lastIndex
                        val chordEnd = if (last) line.length else (fragment.last + 1).coerceAtMost(line.length)
                        if (!last || chordStart < chordEnd) {
                            appendRow(line.substring(chordStart, chordEnd), index, chordStart)
                        }
                        appendRow(next.substring(fragment), index + 1, fragment.first)
                    }
                    index++
                } else {
                    appendRow(line, index, 0)
                }
            } else if (!isTab && line.length - 1 > width) {
                for (fragment in wrap(line, width)) {
                    appendRow(line.substring(fragment), index, fragment.first)
                }
            } else {
                appendRow(line, index, 0)
            }
            index++
        }
        return result
    }

    private fun wrap(line: String, width: Int): List<IntRange> {
        val fragments = mutableListOf<IntRange>()
        var start = 0
        while (line.length - start > width) {
            val column = start + width
            var space = column
            while (space > start + 1 && line[space] != ' ') space--
            // With no breakable space, cut at the column instead of stalling the reader.
            val split = if (space > start + 1) space else column
            fragments += start until split
            start = split
        }
        if (start < line.length) fragments += start until line.length
        return fragments
    }
}
