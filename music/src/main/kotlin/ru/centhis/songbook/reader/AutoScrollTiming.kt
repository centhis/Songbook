// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

class AutoScrollTiming(val durationMillis: Int, contentHeight: Int, viewportHeight: Int, speed: Int) {
    val frameIntervalMillis: Long = ((durationMillis + speed * 1000L) / 10_000).coerceAtLeast(1)
    val frameDistancePixels: Double = contentHeight / 10_000.0
    val scrollDistancePixels: Int = (contentHeight - viewportHeight).coerceAtLeast(0)
}
