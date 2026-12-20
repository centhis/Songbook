// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import ru.centhis.songbook.data.Song
import ru.centhis.songbook.util.ChordNotation

/** Source coordinates are zero-based and refer to the line before transposition. */
data class SongRow(val text: String, val isChord: Boolean, val sourceLineIndex: Int, val startColumn: Int)

object SongLayout {
    private data class Mark(val column: Int, val text: String)
    private val nonSpace = Regex("""[^\s\p{Z}]+""")

    fun rows(lines: List<String>, columns: Int, semitones: Int): List<SongRow> =
        rows(Song(lines), columns, semitones)

    fun rows(song: Song, columns: Int, semitones: Int, fits: (String) -> Boolean = { true }): List<SongRow> {
        val width = columns.coerceAtLeast(1)
        fun fitsRow(text: String) = text.length <= width && fits(text)
        val rows = mutableListOf<SongRow>()
        val lines = song.lines
        var index = 0
        while (index < lines.size) {
            val source = lines[index]
            val tokens = song.tokens[index]
            if (tokens.isEmpty()) {
                if (ChordNotation.isTabLine(source) || source.isEmpty()) {
                    rows += SongRow(source, false, index, 0)
                } else {
                    var start = 0
                    while (start < source.length) {
                        val end = breakAt(source, start, width, fits)
                        rows += SongRow(source.substring(start, end), false, index, start)
                        start = end
                    }
                }
                index++
                continue
            }

            // Keep source columns as anchors. An accidental added by transposition
            // consumes padding before the next mark, never part of that mark.
            val marks = buildList {
                var offset = 0
                fun decorations(end: Int) {
                    nonSpace.findAll(source.substring(offset, end)).forEach {
                        add(Mark(offset + it.range.first, it.value))
                    }
                }
                for (token in tokens) {
                    decorations(token.range.first)
                    add(Mark(token.range.first, token.resolve(semitones, song.usesH).name))
                    offset = token.range.last + 1
                }
                decorations(source.length)
            }
            val lyric = lines.getOrNull(index + 1)?.takeIf {
                it.isNotBlank() && song.tokens[index + 1].isEmpty() && !ChordNotation.isTabLine(it)
            }
            var cursor = 0
            var start = 0
            do {
                var end = if (lyric == null) Int.MAX_VALUE else breakAt(lyric, start, width, fits)
                // If the last chord overhangs the edge, wrap the word under it as well.
                if (lyric != null) {
                    val preview = StringBuilder()
                    for (i in cursor until marks.size) {
                        val mark = marks[i]
                        if (mark.column >= end) break
                        appendMark(preview, mark, start)
                        if (!fitsRow(preview.toString())) {
                            val space = lyric.lastIndexOf(' ', mark.column)
                            if (space > start && lyric.substring(start, space).isNotBlank()) end = space
                            break
                        }
                    }
                }
                var lyricPrinted = false
                var origin = start
                val line = StringBuilder()
                fun flush() {
                    if (line.isNotEmpty()) rows += SongRow(line.toString(), true, index, origin)
                    line.clear()
                }
                while (cursor < marks.size) {
                    val mark = marks[cursor]
                    if (lyric != null && end < lyric.length && mark.column >= end) break
                    val length = line.length
                    appendMark(line, mark, origin)
                    // A chord after the final sung word can use the remaining
                    // right margin. If full, put the coda after the sung line.
                    val trailing = lyric != null && mark.column >= lyric.length
                    if (trailing && !fitsRow(line.toString())) {
                        val minGap = if (length == 0) 0 else 1
                        var gap = minOf(mark.column - origin, width - mark.text.length) - length
                        while (gap >= minGap) {
                            line.setLength(length)
                            repeat(gap) { line.append(' ') }
                            line.append(mark.text)
                            if (fitsRow(line.toString())) break
                            gap--
                        }
                    }
                    if (!fitsRow(line.toString())) {
                        line.setLength(length)
                        flush()
                        if (lyric != null && trailing && !lyricPrinted) {
                            rows += SongRow(lyric.substring(start, end), false, index + 1, start)
                            lyricPrinted = true
                        }
                        origin = mark.column
                        line.append(mark.text)
                    }
                    cursor++
                }
                if (lyric != null && end < lyric.length && semitones == 0 && line.isNotEmpty()) {
                    val padded = line.toString().padEnd(minOf(end, source.length) - origin)
                    if (fitsRow(padded)) line.append(padded.substring(line.length))
                }
                flush()
                if (lyric != null && !lyricPrinted) rows += SongRow(lyric.substring(start, end), false, index + 1, start)
                start = end
            } while (lyric != null && start < lyric.length)
            index += if (lyric != null) 2 else 1
        }
        return rows
    }

    private fun appendMark(line: StringBuilder, mark: Mark, origin: Int) {
        val gap = mark.column - origin - line.length
        if (gap > 0) repeat(gap) { line.append(' ') }
        else if (line.isNotEmpty() && (line.last().isLetterOrDigit() || line.last() in "#♯♭)+°") && mark.text.first().isLetter()) line.append(' ')
        line.append(mark.text)
    }

    private fun breakAt(text: String, start: Int, width: Int, fits: (String) -> Boolean): Int {
        val first = text.offsetByCodePoints(start, 1)
        var end = minOf(text.length, start + width).coerceAtLeast(first)
        if (text[end - 1].isHighSurrogate() && end < text.length && text[end].isLowSurrogate()) end--
        while (end > first && !fits(text.substring(start, end))) end = text.offsetByCodePoints(end, -1)
        if (end == text.length) return end
        for (i in end downTo start + 1) {
            if (text[i].isWhitespace() && text.substring(start, i).isNotBlank()) return i
        }
        return end
    }
}
