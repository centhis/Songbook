// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.centhis.songbook.R

/** Maps a source word to one or more visible fragments after line wrapping. */
internal class LyricHighlight(private val scroll: ScrollView, private val layout: LinearLayout) {
    private var rows = emptyList<SongRow>()
    private val marked = mutableListOf<TextView>()
    private var current: LyricWord? = null

    private var intervals = emptyList<IntRange>()

    fun bind(rendered: List<SongRow>, words: List<LyricWord>) {
        val byLine = words.indices.groupBy { words[it].line }
        intervals = rendered.map { row ->
            val columns = row.startColumn until row.startColumn + row.text.length
            val indices = byLine[row.sourceLineIndex].orEmpty().filter { index ->
                val word = words[index].columns
                word.first <= columns.last && word.last >= columns.first
            }
            if (indices.isEmpty() || row.isChord) IntRange.EMPTY else indices.first()..indices.last()
        }
        rows = rendered
        marked.clear()
        current?.let(::show)
    }

    fun visibleWords(): IntRange {
        if (layout.childCount != intervals.size || scroll.height == 0) return IntRange.EMPTY
        val top = scroll.scrollY
        val bottom = top + scroll.height
        var first = -1
        var last = -1
        for (i in intervals.indices) {
            val row = layout.getChildAt(i)
            if (row.top >= bottom) break
            if (row.bottom <= top || intervals[i].isEmpty()) continue
            if (first < 0) first = intervals[i].first
            last = intervals[i].last
        }
        return if (first < 0) IntRange.EMPTY else first..last
    }

    fun geometry(): ScoreLayout {
        val lines = intervals.mapIndexedNotNull { i, words ->
            val row = layout.getChildAt(i) ?: return@mapIndexedNotNull null
            if (words.isEmpty()) null else PrintedLine(words, row.top, row.bottom)
        }
        return ScoreLayout(lines, layout.height)
    }

    fun clear() {
        marked.forEach { it.text = it.text.toString() }
        marked.clear()
        current = null
    }

    fun show(word: LyricWord) {
        clear()
        current = word
        rows.forEachIndexed { i, row ->
            if (row.sourceLineIndex != word.line || row.isChord) return@forEachIndexed
            val start = (word.columns.first - row.startColumn).coerceAtLeast(0)
            val end = (word.columns.last + 1 - row.startColumn).coerceAtMost(row.text.length)
            if (start >= end) return@forEachIndexed
            val view = layout.getChildAt(i) as TextView
            val color = view.context.getColor(R.color.sb_accent)
            val ink = view.context.getColor(R.color.sb_on_accent)
            view.text = SpannableString(view.text.toString()).apply {
                setSpan(BackgroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(ink), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            marked.add(view)
        }
    }
}
