// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnLayout
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Song

internal fun LinearLayout.renderSongText(
    song: Song,
    fontSize: Int,
    semitones: Int,
    onRendered: (List<SongRow>) -> Unit,
) {
    // Do not replace children while LinearLayout is laying them out.
    doOnLayout {
        post {
            val paint = songTextView(fontSize).paint
            val available = (width - paddingLeft - paddingRight - 1).coerceAtLeast(1)
            val columns = (available / paint.measureText("a")).toInt().coerceIn(1, 156)
            val rows = SongLayout.rows(song, columns, semitones) { paint.measureText(it) <= available }
            val lyrics = context.getColor(R.color.sb_text)
            val chords = context.getColor(R.color.sb_accent)
            val chordSpacing = resources.getDimensionPixelSize(R.dimen.reader_chord_row_spacing)
            val lyricSpacing = resources.getDimensionPixelSize(R.dimen.reader_lyric_row_spacing)
            removeAllViews()
            rows.forEachIndexed { index, row ->
                val previous = rows.getOrNull(index - 1)
                addView(songTextView(fontSize).apply {
                    val display = row.text.replace('\t', ' ')
                    text = display
                    // Tablature and a single long symbol must fit without clipping.
                    val measured = paint.measureText(display)
                    if (measured > available) textScaleX = available / measured
                    setTextColor(if (row.isChord) chords else lyrics)
                    (layoutParams as LinearLayout.LayoutParams).topMargin = when {
                        previous == null -> 0
                        row.isChord && !previous.isChord && previous.text.isNotBlank() -> chordSpacing
                        !row.isChord && previous.isChord -> lyricSpacing
                        else -> 0
                    }
                })
            }
            onRendered(rows)
        }
    }
}

private fun LinearLayout.songTextView(fontSize: Int) = TextView(context).apply {
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    )
    setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize.toFloat())
    typeface = Typeface.MONOSPACE
    includeFontPadding = false
    maxLines = 1
}
