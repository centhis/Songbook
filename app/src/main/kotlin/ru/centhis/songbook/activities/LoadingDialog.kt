// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import ru.centhis.songbook.R
import kotlin.math.roundToInt

internal fun Context.showLoadingDialog(): AlertDialog {
    val density = resources.displayMetrics.density
    val padding = (24 * density).roundToInt()
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(padding, padding, padding, padding)
        val spinnerSize = (36 * density).roundToInt()
        addView(ProgressBar(context), LinearLayout.LayoutParams(spinnerSize, spinnerSize))
        val label = TextView(context).apply { setText(R.string.loading) }
        addView(label, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            marginStart = (16 * density).roundToInt()
        })
    }
    return AlertDialog.Builder(this)
        .setView(content)
        .setCancelable(false)
        .show()
}
