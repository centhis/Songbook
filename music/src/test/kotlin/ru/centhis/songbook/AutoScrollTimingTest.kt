package ru.centhis.songbook

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.centhis.songbook.reader.AutoScrollTiming

class AutoScrollTimingTest {
    @Test
    fun adjustsFrameIntervalWhileKeepingAudioDurationAndScrollDistance() {
        val timing = AutoScrollTiming(110_000, 20_000, 800, 15)
        assertEquals(110_000, timing.durationMillis)
        assertEquals(12L, timing.frameIntervalMillis)
        assertEquals(2.0, timing.frameDistancePixels, 0.0)
        assertEquals(19_200, timing.scrollDistancePixels)
    }

    @Test
    fun keepsPositiveIntervalForShortAudioAndLargeNegativeSpeedAdjustment() {
        val timing = AutoScrollTiming(1_000, 200, 800, -99)
        assertEquals(1L, timing.frameIntervalMillis)
        assertEquals(0, timing.scrollDistancePixels)
    }
}
