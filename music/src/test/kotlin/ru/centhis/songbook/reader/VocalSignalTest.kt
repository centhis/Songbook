// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VocalSignalTest {
    @Test
    fun matchesOfflineSpectralAttenuationAndResampling() {
        val input = syntheticInput()
        val output = ShortArray(input.size)
        val count = VocalSignal().process(input, input.size, output)
        assertEquals(4327, count)

        // Reference samples from the 1024-point Hann, 256-hop FFT prototype,
        // followed by linear interpolation at 1.15x and PCM quantization.
        val reference = mapOf(
            0 to -9933, 1 to -3713, 2 to -1674, 10 to -1427, 19 to 911,
            20 to -4960, 21 to -47, 100 to 1910, 300 to 312, 443 to 2172,
            1024 to -2311, 1500 to 2759, 3000 to 2948, 4326 to 1408
        )
        for ((index, expected) in reference) {
            assertTrue("sample $index: expected $expected, got ${output[index]}", abs(output[index].toInt() - expected) <= 1)
        }
    }

    @Test
    fun producesIdenticalOutputAcrossChunkSizes() {
        val input = syntheticInput()
        val whole = ShortArray(input.size)
        val wholeCount = VocalSignal().process(input, input.size, whole)
        val signal = VocalSignal()
        val streamed = ShortArray(input.size)
        val buffer = ShortArray(317)
        val output = ShortArray(buffer.size)
        var inputPosition = 0
        var outputPosition = 0
        while (inputPosition < input.size) {
            val count = minOf(buffer.size, input.size - inputPosition)
            input.copyInto(buffer, endIndex = inputPosition + count, startIndex = inputPosition)
            val written = signal.process(buffer, count, output)
            output.copyInto(streamed, outputPosition, endIndex = written)
            inputPosition += count
            outputPosition += written
        }
        assertEquals(wholeCount, outputPosition)
        assertArrayEquals(whole.copyOf(wholeCount), streamed.copyOf(outputPosition))
    }

    @Test
    fun preservesSilenceAndWaitsForFilterLookahead() {
        val signal = VocalSignal()
        val silence = ShortArray(1024)
        val output = ShortArray(silence.size) { 42 }
        assertEquals(0, signal.process(silence, 1024, output))
        assertEquals(1, signal.process(silence, 1, output))
        assertEquals(0, output[0].toInt())
        val written = signal.process(silence, silence.size, output)
        assertArrayEquals(ShortArray(written), output.copyOf(written))
    }

    private fun syntheticInput() = ShortArray(6000) { i ->
        (i * 7919 % 20001 - 10000 + (i % 64 - 32) * 200).toShort()
    }
}
