// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.graphics.Color
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import ru.centhis.songbook.databinding.RecordingIndicatorBinding
import ru.centhis.songbook.reader.DiagnosticPanel
import ru.centhis.songbook.reader.Motion
import ru.centhis.songbook.reader.ScrollConfig as C
import ru.centhis.songbook.reader.Sound
import ru.centhis.songbook.speech.Analysis

/** Fixed, single-line fields keep the measured song viewport stable. */
internal class ScrollPanel(header: FrameLayout, footer: FrameLayout) : DiagnosticPanel {
    private val context = footer.context
    private val indicator = RecordingIndicatorBinding.inflate(LayoutInflater.from(context), header, true).root
    private val column = LinearLayout(footer.context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.rgb(32, 35, 40))
        val inset = (resources.displayMetrics.density * 10).roundToInt()
        setPadding(inset, inset / 2, inset, inset / 2)
    }
    private val rows = List(8) {
        TextView(footer.context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setLines(1)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            column.addView(this, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }
    private val fields = Array(C.streams + 1) { "" }
    private val timestamps = LongArray(fields.size)

    init {
        header.visibility = View.VISIBLE
        footer.addView(column)
        footer.visibility = View.VISIBLE
        clear()
    }

    override fun recordingStarted() {
        indicator.visibility = View.VISIBLE
    }

    override fun clear() {
        indicator.visibility = View.INVISIBLE
        fields.fill("")
        timestamps.fill(0)
        rows[0].setTextColor(Color.LTGRAY)
        rows[0].text = context.getString(R.string.diagnostic_voice, "—", "—")
        rows[1].text = context.getString(R.string.diagnostic_motion, "ОЖИДАНИЕ")
        renderFields()
        rows[6].text = context.getString(R.string.diagnostic_position, "—", "—")
        rows[7].text = context.getString(R.string.diagnostic_speed, 0)
    }

    private fun renderFields() {
        for (i in 0 until C.streams) rows[2 + i].text = context.getString(R.string.diagnostic_vosk, i + 1, fields[i])
        rows[5].text = context.getString(R.string.diagnostic_phrase, fields.last())
    }

    override fun update(result: Analysis, speed: Double) {
        val frame = result.frame
        result.raw.forEachIndexed { i, raw ->
            if (raw != null && raw.text.isNotEmpty()) {
                fields[i] = raw.text
                timestamps[i] = frame.time
            }
        }
        frame.match?.let {
            fields[C.streams] = it.phrase
            timestamps[C.streams] = frame.time
        }
        if (frame.time % C.analysisMs != 0L) return
        fields.indices.forEach { if (frame.time - timestamps[it] > C.clearMs) fields[it] = "" }
        val (label, color) = when (frame.voice.sound) {
            Sound.SINGING -> "ПЕНИЕ" to Color.rgb(121, 230, 158)
            Sound.INSTRUMENT -> "ИНСТРУМЕНТ" to Color.rgb(255, 210, 92)
            Sound.NOISE -> "ТИШИНА/ШУМ" to Color.LTGRAY
        }
        rows[0].setTextColor(color)
        rows[0].text = context.getString(R.string.diagnostic_voice, label, "${(frame.voice.confidence * 100).roundToInt()}%")
        val state = when (frame.state) {
            Motion.WAITING -> "ОЖИДАНИЕ"
            Motion.MOVING -> "ПРОКРУТКА"
            Motion.SLOWING -> "ЗАМЕДЛЕНИЕ"
            Motion.PAUSED -> "ПАУЗА"
            Motion.RECOVERING -> "ВОССТАНОВЛЕНИЕ ПОЗИЦИИ"
        }
        rows[1].text = context.getString(R.string.diagnostic_motion, state)
        renderFields()
        rows[6].text = context.getString(
            R.string.diagnostic_position,
            frame.position?.plus(1)?.toString() ?: "—",
            (frame.predicted.toInt() + 1).toString(),
        )
        rows[7].text = context.getString(R.string.diagnostic_speed, speed.roundToInt())
    }
}
