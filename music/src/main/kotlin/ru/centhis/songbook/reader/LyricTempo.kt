package ru.centhis.songbook.reader

import kotlin.math.exp

/** Words determine pace, voice determines whether the scroll motor runs. */
class LyricTempo {
    private val intervals = ArrayDeque<Double>()
    private var lastWord = -1
    private var lastMatch = 0L
    private var lastVoice: Long? = null
    private var lastFrame: Long? = null
    private var speed = 0.0
    private var centerError = 0.0
    private var millisPerWord = 0.0

    fun active(now: Long) = lastVoice?.let { now - it in 0 until BREAK_MS } == true

    fun voice(now: Long) {
        if (!active(now)) {
            lastWord = -1
            speed = 0.0
            centerError = 0.0
            lastFrame = now
        }
        lastVoice = now
    }

    fun matched(index: Int, now: Long, offsetPixels: Int) {
        if (!active(now) || index == lastWord) return
        if (lastWord >= 0 && index > lastWord) {
            val interval = (now - lastMatch).toDouble() / (index - lastWord)
            if (interval in 140.0..2000.0) {
                if (intervals.size == 5) intervals.removeFirst()
                intervals.addLast(interval)
                if (intervals.size >= 2) {
                    val sorted = intervals.sorted()
                    millisPerWord = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
                }
            }
        }
        lastWord = index
        lastMatch = now
        centerError = offsetPixels.toDouble()
    }

    /** Fractional pixels for this frame. Never seek or catch up after a stalled UI thread. */
    fun advance(now: Long, pixelsPerWord: Double, viewportHeight: Int): Double {
        val elapsed = (now - (lastFrame ?: now)).coerceIn(0, 50)
        lastFrame = now
        if (!active(now) || millisPerWord == 0.0 || viewportHeight <= 0) return 0.0
        val base = pixelsPerWord * 1000 / millisPerWord
        val correction = (centerError * 2 / viewportHeight).coerceIn(-0.85, 1.0)
        val target = minOf(base * (1 + correction), viewportHeight / 6.0)
        speed += (target - speed) * (1 - exp(-elapsed / 1000.0))
        centerError *= exp(-elapsed / 3500.0)
        return speed * elapsed / 1000
    }

    private companion object {
        const val BREAK_MS = 5000L
    }
}
