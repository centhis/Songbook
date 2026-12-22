// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import org.junit.Assert.*
import org.junit.Test
import ru.centhis.songbook.reader.ScrollConfig

class VoiceWindowTest {
    @Test fun quietInputAndSilenceAreNotAmplified() {
        val output = FloatArray(4)
        assertFalse(attenuateWindow(FloatArray(4), output))
        assertFalse(attenuateWindow(FloatArray(4) { 0.001f }, output))
        assertArrayEquals(FloatArray(4), output, 0f)
    }

    @Test fun differentMicGainsProduceTheSameRetryInputAndPreserveTheOriginal() {
        val signal = floatArrayOf(-0.25f, 0.5f, -0.5f, 0.25f)
        val saved = signal.copyOf()
        val quieter = FloatArray(4) { signal[it] / 8 }
        val first = FloatArray(4)
        val second = FloatArray(4)
        assertTrue(attenuateWindow(signal, first))
        assertTrue(attenuateWindow(quieter, second))
        assertArrayEquals(saved, signal, 0f)
        assertArrayEquals(first, second, 1e-7f)
        assertTrue(first[0] < 0 && first[1] > 0)
        val energy = first.sumOf { it.toDouble() * it } / first.size
        assertEquals(ScrollConfig.retryRms, kotlin.math.sqrt(energy), 1e-7)
    }
}
