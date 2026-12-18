package ru.centhis.songbook.reader

import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.doOnLayout
import ru.centhis.songbook.R

/** Maps a source word to one or more visible fragments after line wrapping. */
internal class LyricHighlight(private val scroll: ScrollView, private val layout: LinearLayout) {
    private var rows = emptyList<SongRow>()
    private val marked = mutableListOf<TextView>()
    private var current: LyricWord? = null

    fun bind(rendered: List<SongRow>) {
        rows = rendered
        marked.clear()
        current?.let(::show)
    }

    fun firstVisibleLine(): Int = rows.indices.firstOrNull {
        layout.getChildAt(it).bottom > scroll.scrollY
    }?.let { rows[it].sourceLineIndex } ?: 0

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
            view.text = SpannableString(row.text).apply {
                setSpan(BackgroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(ink), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            marked.add(view)
        }
        val first = marked.firstOrNull() ?: return
        layout.doOnLayout {
            if (first === marked.firstOrNull()) {
                val center = (first.top + marked.last().bottom) / 2
                val target = (center - scroll.height / 2).coerceIn(0, (layout.height - scroll.height).coerceAtLeast(0))
                if (scroll.scrollY != target) scroll.smoothScrollTo(0, target)
            }
        }
    }
}
