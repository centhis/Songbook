// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import androidx.test.platform.app.InstrumentationRegistry
import comparison32.reader.LyricTempo
import comparison32.reader.LyricsTracker
import comparison32.speech.VoiceDetector
import comparison32.speech.VoiceEvidence
import comparison32.speech.withSongDecoder
import org.junit.Assume.assumeTrue
import org.junit.Test

class Replay32Test {
    @Test fun replay() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("scrollReplay") == "true")
        val r = Replay()
        val tempo = LyricTempo()
        fun visible(): IntRange {
            val shown = r.rows.filter { it.bottom > r.y && it.top < r.y + r.height }
            return if (shown.isEmpty()) IntRange.EMPTY else shown.first().words.first..shown.last().words.last
        }
        var top: Int? = null
        var fraction = 0.0
        var hints = 0
        val tracker = LyricsTracker(r.lyrics, 0, visible())
        VoiceDetector(r.context.assets).use { detector ->
            withSongDecoder(r.model, tracker) { decoder ->
                r.run("baseline", { now ->
                    if (tempo.active(now)) {
                        fraction += tempo.advance(now, r.document.toDouble() / r.lyrics.size, r.height, top?.minus(r.y))
                    }
                    fraction.toInt().also { fraction -= it }
                }) { samples, time ->
                    decoder.updateWindow(visible())
                    val match = decoder.accept(samples, samples.size, tempo.expectedWord(time))
                    hints = if (decoder.heardWords) 20 else maxOf(0, hints - 1)
                    when (detector.accept(samples)) {
                        VoiceEvidence.CONFIRMED -> tempo.voice(time)
                        VoiceEvidence.ACCOMPANIED -> tempo.possibleVoice(time)
                        VoiceEvidence.WEAK -> if (hints > 0) tempo.possibleVoice(time)
                        else -> Unit
                    }
                    if (match != null && match in visible()) {
                        val row = r.rows[r.layout.line(match)]
                        top = row.top
                        tempo.matched(match, time, (row.top + row.bottom - r.height) / 2 - r.y)
                    }
                    val moving = tempo.active(time)
                    "${tempo.expectedWord(time) ?: 0.0},${match ?: ""},${if (moving) tempo.speed else 0.0},${if (moving) "MOVING" else "PAUSED"}"
                }
            }
        }
    }
}
