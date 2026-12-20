// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Fourth-order Butterworth high-pass for a second reading of the original
 * performance at normal speed. Retains consonants over a loud guitar bass. */
class BassCut(sampleRate: Int) {
    private class Section(omega: Double, q: Double) {
        private val alpha = sin(omega) / (2 * q)
        private val gain = (1 + cos(omega)) / (2 * (1 + alpha))
        private val a1 = -2 * cos(omega) / (1 + alpha)
        private val a2 = (1 - alpha) / (1 + alpha)
        private var delay1 = 0.0
        private var delay2 = 0.0

        fun apply(sample: Double): Double {
            val scaled = gain * sample
            val result = scaled + delay1
            delay1 = delay2 - 2 * scaled - a1 * result
            delay2 = scaled - a2 * result
            return result
        }
    }

    private val cutoff = 2 * PI * ScrollConfig.bassHz / sampleRate
    private val first = Section(cutoff, 0.5411961)
    private val second = Section(cutoff, 1.306563)

    fun process(input: ShortArray, count: Int, output: ShortArray) {
        for (i in 0 until count) {
            val sample = second.apply(first.apply(input[i].toDouble()))
            output[i] = sample.toInt().coerceIn(-32768, 32767).toShort()
        }
    }
}
