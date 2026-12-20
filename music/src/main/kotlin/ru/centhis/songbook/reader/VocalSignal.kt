// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Streaming spectral attenuation and 1.15x resampling of mono 16-bit PCM. */
class VocalSignal {
    private companion object {
        const val WINDOW_SIZE = ScrollConfig.fftSize
        const val HOP_SIZE = WINDOW_SIZE / ScrollConfig.fftOverlap
        const val LAST_BIN = WINDOW_SIZE / 2
        const val SMOOTH_RADIUS = ScrollConfig.spectralRadius
        const val SPEED_NUMERATOR = ScrollConfig.speedNumerator
        const val SPEED_DENOMINATOR = ScrollConfig.speedDenominator
    }

    private val window = DoubleArray(WINDOW_SIZE) { i ->
        0.5 - 0.5 * cos(2 * PI * i / (WINDOW_SIZE - 1))
    }
    private val inputFrame = DoubleArray(WINDOW_SIZE)
    private val overlap = DoubleArray(WINDOW_SIZE)
    private val completedHop = DoubleArray(HOP_SIZE)
    private val real = DoubleArray(WINDOW_SIZE)
    private val imaginary = DoubleArray(WINDOW_SIZE)
    private val average = DoubleArray(LAST_BIN + 1)
    private val bitReversed = IntArray(WINDOW_SIZE) { Integer.reverse(it) ushr (32 - WINDOW_SIZE.countTrailingZeroBits()) }
    private val cosine = DoubleArray(LAST_BIN) { cos(2 * PI * it / WINDOW_SIZE) }
    private val sine = DoubleArray(LAST_BIN) { sin(2 * PI * it / WINDOW_SIZE) }

    private var hopPosition = 0
    private var warmupRemaining = WINDOW_SIZE
    private var previousSample = 0.0
    private var nextSampleOffset = SPEED_DENOMINATOR

    /**
     * Consumes [count] input samples and returns the number written to [output].
     * After a 1024-sample lookahead, the filter emits the finalized waveform at 1/1.15
     * of the input sample count. Keep one instance for a continuous recording.
     */
    fun process(input: ShortArray, count: Int, output: ShortArray): Int {
        require(count in 0..input.size && output.size >= count)
        var written = 0
        for (i in 0 until count) {
            val sample = input[i]
            if (warmupRemaining > 0) {
                warmupRemaining--
            } else {
                val filtered = completedHop[hopPosition]
                if (nextSampleOffset <= SPEED_DENOMINATOR) {
                    val fraction = nextSampleOffset.toDouble() / SPEED_DENOMINATOR
                    val interpolated = previousSample + fraction * (filtered - previousSample)
                    output[written++] = interpolated.toInt().coerceIn(-32767, 32767).toShort()
                    nextSampleOffset += SPEED_NUMERATOR
                }
                nextSampleOffset -= SPEED_DENOMINATOR
                previousSample = filtered
            }

            inputFrame[WINDOW_SIZE - HOP_SIZE + hopPosition] = sample.toDouble()
            hopPosition++
            if (hopPosition == HOP_SIZE) {
                finishFrame()
                hopPosition = 0
            }
        }
        return written
    }

    private fun finishFrame() {
        for (i in 0 until WINDOW_SIZE) {
            real[i] = inputFrame[i] * window[i]
            imaginary[i] = 0.0
        }
        transform(inverse = false)

        // Persistent peaks are attenuated relative to their neighboring frequency bins.
        for (bin in 0..LAST_BIN) {
            val magnitude = sqrt(real[bin] * real[bin] + imaginary[bin] * imaginary[bin])
            average[bin] += ScrollConfig.spectralRate * (magnitude - average[bin])
        }
        var sum = 0.0
        for (bin in 0..SMOOTH_RADIUS) sum += average[bin]
        for (bin in 0..LAST_BIN) {
            val smoothed = sum / (2 * SMOOTH_RADIUS + 1)
            val mask = (ScrollConfig.attenuation * smoothed / (average[bin] + 1)).coerceIn(ScrollConfig.minGain, 1.0)
            real[bin] *= mask
            imaginary[bin] *= mask
            if (bin in 1 until LAST_BIN) {
                real[WINDOW_SIZE - bin] *= mask
                imaginary[WINDOW_SIZE - bin] *= mask
            }
            if (bin >= SMOOTH_RADIUS) sum -= average[bin - SMOOTH_RADIUS]
            if (bin + SMOOTH_RADIUS < LAST_BIN) sum += average[bin + SMOOTH_RADIUS + 1]
        }

        transform(inverse = true)
        for (i in 0 until WINDOW_SIZE) {
            overlap[i] += real[i] * window[i] / (WINDOW_SIZE * 1.5)
        }
        overlap.copyInto(completedHop, endIndex = HOP_SIZE)
        overlap.copyInto(overlap, startIndex = HOP_SIZE)
        overlap.fill(0.0, WINDOW_SIZE - HOP_SIZE)
        inputFrame.copyInto(inputFrame, startIndex = HOP_SIZE)
    }

    private fun transform(inverse: Boolean) {
        for (i in 0 until WINDOW_SIZE) {
            val j = bitReversed[i]
            if (j > i) {
                val re = real[i]
                val im = imaginary[i]
                real[i] = real[j]
                imaginary[i] = imaginary[j]
                real[j] = re
                imaginary[j] = im
            }
        }

        var length = 2
        while (length <= WINDOW_SIZE) {
            val half = length / 2
            val stride = WINDOW_SIZE / length
            for (start in 0 until WINDOW_SIZE step length) {
                for (offset in 0 until half) {
                    val root = offset * stride
                    val c = cosine[root]
                    val s = if (inverse) sine[root] else -sine[root]
                    val left = start + offset
                    val right = left + half
                    val re = real[right] * c - imaginary[right] * s
                    val im = real[right] * s + imaginary[right] * c
                    real[right] = real[left] - re
                    imaginary[right] = imaginary[left] - im
                    real[left] += re
                    imaginary[left] += im
                }
            }
            length *= 2
        }
    }
}
