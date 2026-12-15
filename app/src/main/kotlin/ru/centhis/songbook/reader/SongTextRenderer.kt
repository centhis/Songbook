package ru.centhis.songbook.reader

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnLayout
import ru.centhis.songbook.data.SettingsContract

internal fun LinearLayout.renderSongText(lines: List<String>, fontSize: Int, semitones: Int) {
    // Do not replace children while LinearLayout is laying them out.
    doOnLayout {
        post {
            val paint = songTextView(fontSize).paint
            val available = width - paddingLeft - paddingRight - 2 * ROW_MARGIN
            val columns = (available / paint.measureText("a")).toInt().coerceIn(1, 156)
            val rows = SongLayout.rows(lines, columns, semitones)
            removeAllViews()
            for (row in rows) {
                addView(songTextView(fontSize).apply {
                    text = row.text
                    if (row.isChord) setTextColor(SettingsContract.CHORDS_COLOR)
                })
            }
        }
    }
}

private const val ROW_MARGIN = 10

private fun LinearLayout.songTextView(fontSize: Int) = TextView(context).apply {
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply {
        marginStart = ROW_MARGIN
        marginEnd = ROW_MARGIN
    }
    setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize.toFloat())
    typeface = Typeface.MONOSPACE
    maxLines = 1
}
