// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import java.io.Closeable
import android.widget.FrameLayout
import ru.centhis.songbook.speech.Analysis

/** Implemented exclusively in the diagnostic APK. IO stays on the microphone worker. */
internal interface ScrollRecordings {
    fun panel(header: FrameLayout, footer: FrameLayout): DiagnosticPanel
    fun openRecording(language: String): ScrollRecording
}

internal interface ScrollRecording : Closeable {
    fun append(samples: ShortArray, metrics: ScrollMetrics)
}

internal interface DiagnosticPanel {
    fun recordingStarted()
    fun update(result: Analysis, speed: Double)
    fun clear()
}

internal data class ScrollMetrics(val frame: PerformanceFrame, val scrollY: Int, val height: Int, val speed: Double)
