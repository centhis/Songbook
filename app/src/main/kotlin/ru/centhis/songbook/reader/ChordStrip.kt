// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.util.Fingering
import ru.centhis.songbook.util.Fingerings
import ru.centhis.songbook.util.Instrument

private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

internal suspend fun HorizontalScrollView.showChords(
    song: Song,
    semitones: Int,
    instrument: Instrument,
    selected: (String) -> String?,
    save: (String, String) -> Unit,
) {
    val strip = getChildAt(0) as LinearLayout
    // Settle the viewport before rendering the first lyric or measuring smart scroll.
    val chords = song.symbols(semitones)
    strip.removeAllViews()
    isVisible = chords.isNotEmpty()
    if (chords.isEmpty()) return
    val diagrams = withContext(Dispatchers.Default) {
        chords.map { it to Fingerings.forChord(it, instrument) }
    }
    for ((chord, variants) in diagrams) {
        val key = "fingering.$instrument.${chord.key}"
        val card = ChordCard(context)
        val id = selected(key)
        card.bind(chord.name, variants.find { it.id == id } ?: variants.firstOrNull())
        if (variants.isNotEmpty()) card.setOnClickListener {
            card.choose(chord.name, variants) { choice ->
                save(key, choice.id)
                // Enharmonic aliases share one setting.
                for (i in diagrams.indices) {
                    val other = diagrams[i].first
                    if (other.key == chord.key) (strip.getChildAt(i) as ChordCard).bind(other.name, choice)
                }
            }
        }
        strip.addView(card, context.dp(94), ViewGroup.LayoutParams.MATCH_PARENT)
    }
}

private fun ChordCard.choose(name: String, variants: List<Fingering>, onChoice: (Fingering) -> Unit) {
    val grid = GridView(context).apply {
        numColumns = GridView.AUTO_FIT
        columnWidth = context.dp(90)
        val inset = context.dp(8)
        setPadding(inset, inset, inset, inset)
        adapter = object : BaseAdapter() {
            override fun getCount() = variants.size
            override fun getItem(position: Int) = variants[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val card = convertView as? ChordCard ?: ChordCard(context).apply {
                    layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(114))
                }
                val variant = variants[position]
                card.bind(name, variant, variant == this@choose.shape)
                return card
            }
        }
    }
    val dialog = AlertDialog.Builder(context)
        .setTitle(context.getString(R.string.reader_choose_chord, name))
        .setView(grid)
        .setNegativeButton(R.string.cancel, null)
        .show()
    grid.setOnItemClickListener { _, _, position, _ ->
        onChoice(variants[position])
        dialog.dismiss()
    }
    grid.setSelection(variants.indexOf(shape).coerceAtLeast(0))
}

private class ChordCard(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        strokeCap = Paint.Cap.ROUND
    }
    private val accent = context.getColor(R.color.sb_accent)
    private val muted = context.getColor(R.color.sb_muted)
    private val tint = context.getColor(R.color.sb_tint)
    private var name = ""
    private var currentChoice = false
    var shape: Fingering? = null
        private set

    fun bind(label: String, fingering: Fingering?, chosen: Boolean = false) {
        name = label
        shape = fingering
        currentChoice = chosen
        stateDescription = if (chosen) context.getString(R.string.reader_chord_selected) else null
        val frets = fingering?.id?.replace("-1", "×") ?: context.getString(R.string.reader_no_chord)
        contentDescription = context.getString(R.string.reader_chord_diagram, label, frets)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width / 94f, height / 114f)
        canvas.translate((width - 94 * scale) / 2, 0f)
        canvas.scale(scale, scale)
        if (currentChoice || isPressed || isFocused) {
            ink.color = tint
            canvas.drawRoundRect(2f, 2f, 92f, 112f, 12f, 12f, ink)
        }
        ink.color = accent
        ink.textSize = 16f
        ink.textScaleX = minOf(1f, 86f / ink.measureText(name))
        canvas.drawText(name, 47f, 19f, ink)
        ink.textScaleX = 1f
        ink.color = muted
        ink.textSize = 11f
        val diagram = shape
        if (diagram == null) {
            canvas.drawText(context.getString(R.string.reader_no_chord), 47f, 67f, ink)
            return
        }
        val strings = diagram.frets.lastIndex
        val step = if (strings == 5) 12f else 16f
        fun x(i: Int) = 47f + (i - strings / 2f) * step
        fun y(fret: Int) = 46f + (fret - diagram.firstFret) * 16f
        ink.strokeWidth = 1f
        diagram.frets.forEachIndexed { i, fret ->
            val cx = x(i)
            canvas.drawLine(cx, 38f, cx, 102f, ink)
            if (fret == 0) {
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = 1.5f
                canvas.drawCircle(cx, 30f, 3f, ink)
                ink.style = Paint.Style.FILL
                ink.strokeWidth = 1f
            } else if (fret < 0) {
                canvas.drawLine(cx - 3, 27f, cx + 3, 33f, ink)
                canvas.drawLine(cx + 3, 27f, cx - 3, 33f, ink)
            }
        }
        if (diagram.firstFret > 1) canvas.drawText(diagram.firstFret.toString(), x(0) - 10, 50f, ink)
        for (i in 0..4) {
            ink.strokeWidth = if (i == 0 && diagram.firstFret == 1) 3f else 1f
            val cy = 38f + i * 16
            canvas.drawLine(x(0), cy, x(strings), cy, ink)
        }
        ink.color = accent
        ink.strokeWidth = 9f
        for (range in diagram.barres) {
            val cy = y(diagram.frets[range.first])
            canvas.drawLine(x(range.first), cy, x(range.last), cy, ink)
        }
        diagram.frets.forEachIndexed { i, fret ->
            if (fret > 0) canvas.drawCircle(x(i), y(fret), 4.5f, ink)
        }
    }
}
