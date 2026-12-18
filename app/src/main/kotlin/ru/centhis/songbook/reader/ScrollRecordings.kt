package ru.centhis.songbook.reader

import java.io.Closeable
import ru.centhis.songbook.speech.VoiceEvidence

/** Implemented exclusively in the diagnostic APK. IO stays on the microphone worker. */
internal interface ScrollRecordings {
    fun openRecording(language: String): ScrollRecording
}

internal interface ScrollRecording : Closeable {
    fun append(samples: ShortArray, metrics: ScrollMetrics)
}

internal data class ScrollMetrics(
    val time: Long,
    val evidence: VoiceEvidence,
    val supported: Boolean,
    val match: Int?,
    val offset: Int?,
    val rowTop: Int?,
    val scrollY: Int,
    val height: Int,
    val pixelsPerWord: Double,
    val window: IntRange,
    val expected: Double?,
    val speed: Double,
    val active: Boolean,
    val braking: Boolean,
)
