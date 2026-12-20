// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BassCutTest {
    private fun tone(hz: Int) = ShortArray(16_000) { (10_000 * sin(2 * PI * hz * it / 16_000)).toInt().toShort() }

    @Test fun attenuatesBassAndRetainsHighFrequencies() {
        fun power(hz: Int): Double {
            val input = tone(hz)
            val output = ShortArray(input.size)
            BassCut(16_000).process(input, input.size, output)
            return output.drop(800).map { it.toDouble() * it }.average()
        }
        assertTrue(power(100) < 150_000)
        assertTrue(power(1_000) > 49_000_000)
    }

    @Test fun processesBlocksWithoutBreaks() {
        val input = tone(265)
        val expected = ShortArray(input.size)
        BassCut(16_000).process(input, input.size, expected)
        val stream = BassCut(16_000)
        val actual = ShortArray(input.size)
        for (offset in input.indices step 1600) {
            val block = input.copyOfRange(offset, offset + 1600)
            stream.process(block, block.size, block)
            block.copyInto(actual, offset)
        }
        assertArrayEquals(expected, actual)
    }
}
