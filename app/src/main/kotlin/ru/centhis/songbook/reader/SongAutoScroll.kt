// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import android.os.SystemClock
import android.widget.ScrollView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class SongAutoScroll(private val scrollView: ScrollView, private val scope: CoroutineScope) {
    private var job: Job? = null

    fun toggle(durationMillis: Int, speed: Int, countdownSeconds: Int) {
        if (job?.isActive == true) {
            stop()
            return
        }

        val content = scrollView.getChildAt(0) ?: return
        val timing = AutoScrollTiming(durationMillis, content.height, scrollView.height, speed)
        scrollView.scrollTo(0, 0)
        job = scope.launch {
            countdown(countdownSeconds)
            val finish = SystemClock.elapsedRealtime() + timing.durationMillis
            var position = 0.0
            while (SystemClock.elapsedRealtime() + timing.frameIntervalMillis <= finish) {
                val frameStart = SystemClock.elapsedRealtime()
                position += timing.frameDistancePixels
                scrollView.scrollTo(0, position.toInt())
                if (position > timing.scrollDistancePixels) break
                val elapsed = SystemClock.elapsedRealtime() - frameStart
                delay(timing.frameIntervalMillis - elapsed % timing.frameIntervalMillis)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun countdown(seconds: Int) {
        val start = SystemClock.elapsedRealtime()
        for (second in seconds downTo 1) {
            val toast = Toast.makeText(scrollView.context, second.toString(), Toast.LENGTH_SHORT)
            toast.show()
            try {
                delay(400)
            } finally {
                toast.cancel()
            }
            val nextTick = start + (seconds - second + 1) * 1000L
            delay((nextTick - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }
}
