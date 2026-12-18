package ru.centhis.songbook.reader

import kotlin.math.exp

/** Words determine pace, voice determines whether the scroll motor runs. */
class LyricTempo {
    private val intervals = ArrayDeque<Double>()
    private var lastWord = -1
    private var lastMatch = 0L
    private var lastVoice: Long? = null
    private var lastHint: Long? = null
    private var hints = 0
    private var anchor = 0.0
    private var anchorTime = 0L
    private var lastFrame: Long? = null
    var speed = 0.0
        private set
    private var starting = true
    private var centerError = 0.0
    private var travelSinceMatch = 0.0
    var braking = false
        private set
    private var millisPerWord = 0.0

    fun active(now: Long) = lastVoice?.let { now - it in 0 until BREAK_MS } == true

    /** Estimated song position, independent of how far the screen has scrolled.
     * Once a break is established, exclude the five-second detection delay too. */
    fun expectedWord(now: Long): Double? {
        if (millisPerWord == 0.0) return null
        val until = if (active(now)) now else lastVoice ?: return null
        return anchor + (until - anchorTime).coerceAtLeast(0) / millisPerWord
    }

    // Sustained vocal evidence can resume an established tempo without words.
    // Require separate observations, not adjacent overlapping YAMNet frames.
    fun possibleVoice(now: Long) {
        val previous = lastHint
        if (previous != null && now - previous < 700) return
        hints = if (previous != null && now - previous <= 2000) hints + 1 else 1
        lastHint = now
        if (hints >= 2 && active(now) || hints >= 3 && millisPerWord > 0) voice(now)
    }

    fun voice(now: Long) {
        if (!active(now)) {
            expectedWord(now)?.let {
                anchor = it
                anchorTime = now
                lastWord = -1
            }
            hints = 0
            lastHint = null
            speed = 0.0
            starting = true
            centerError = 0.0
            travelSinceMatch = 0.0
            lastFrame = now
        }
        lastVoice = now
    }

    fun matched(index: Int, now: Long, offsetPixels: Int) {
        // After a break we already know the pace. Use the first accepted
        // lyric as a new anchor without measuring across the instrumental.
        if (millisPerWord > 0 && !active(now)) {
            voice(now)
            lastWord = -1
        }
        // Two advancing matches at a plausible pace are independent evidence
        // of singing, even when accompaniment masks the voice classifier.
        if (index == lastWord && now - lastMatch < BREAK_MS) return
        if (lastWord >= 0 && index > lastWord) {
            val interval = (now - lastMatch).toDouble() / (index - lastWord)
            if ((active(now) || now - lastMatch < BREAK_MS) && interval in 140.0..2000.0) {
                voice(now)
                if (intervals.size == 5) intervals.removeFirst()
                intervals.addLast(interval)
                if (intervals.size >= 2) {
                    val sorted = intervals.sorted()
                    val median = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
                    // A burst of delayed partials must not redefine the whole song's pace.
                    millisPerWord = if (millisPerWord == 0.0) median else {
                        val change = (median / millisPerWord - 1).coerceIn(-0.4, 0.4)
                        millisPerWord * (1 + change * 0.25)
                    }
                }
            }
        }
        anchor = index.toDouble()
        anchorTime = now
        lastWord = index
        lastMatch = now
        centerError = offsetPixels.toDouble()
        travelSinceMatch = 0.0
    }

    /** Fractional pixels for this frame. Never seek or catch up after a stalled UI thread. */
    fun advance(now: Long, pixelsPerWord: Double, viewportHeight: Int, rowTop: Int? = null): Double {
        val elapsed = (now - (lastFrame ?: now)).coerceIn(0, 50)
        lastFrame = now
        if (!active(now) || millisPerWord == 0.0 || viewportHeight <= 0) return 0.0
        val base = pixelsPerWord * 1000 / millisPerWord
        val age = (now - lastMatch).coerceAtLeast(0)
        val correction = (centerError / viewportHeight).coerceIn(-0.35, 0.45) * exp(-age / 6000.0)
        val cruise = minOf(base * (1 + correction), viewportHeight / 6.0)

        // Keep several seconds of reading room above a fresh match. Use the
        // rendered top so wraps, font changes and manual scrolling are respected.
        val room = rowTop?.toDouble() ?: (viewportHeight / 2.0 + centerError - travelSinceMatch)
        val release = ((age - 2500) / 3500.0).coerceIn(0.0, 1.0)
        val safeSpeed = room.coerceAtLeast(0.0) / 5.0
        val target = cruise - (cruise - safeSpeed).coerceAtLeast(0.0) * (1 - release)
        braking = target < cruise && speed > target
        val response = if (braking) (room * 500 / speed).coerceIn(150.0, 350.0) else 1000.0
        val change = (target - speed) * (1 - exp(-elapsed / response))
        // Returning from near zero must not trap the motor at a crawl.
        val limit = maxOf(speed, cruise * 0.5) * 0.15 * elapsed / 1000
        speed += if (braking || starting && change > 0) change else change.coerceIn(-limit, limit)
        if (speed >= target * 0.8 && speed > 0) starting = false
        val distance = speed * elapsed / 1000
        travelSinceMatch += distance
        return distance
    }

    private companion object {
        const val BREAK_MS = 5000L
    }
}
