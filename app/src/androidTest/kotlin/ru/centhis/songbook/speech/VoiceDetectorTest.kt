package ru.centhis.songbook.speech

import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker
import ru.centhis.songbook.reader.LyricTempo

class VoiceDetectorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun silenceAndPluckedChordDoNotStartVoice() {
        VoiceDetector(context.assets).use { detector ->
            val chunk = ShortArray(CHUNK_SAMPLES)
            repeat(20) { assertFalse(detector.accept(chunk) == VoiceEvidence.CONFIRMED) }
            val tempo = LyricTempo()
            tempo.voice(0)
            tempo.matched(0, 0, 0)
            tempo.matched(1, 500, 0)
            tempo.matched(2, 1000, 0)
            assertFalse(tempo.active(7000))
            val chord = listOf(82.41, 123.47, 164.81, 196.0, 246.94, 329.63)
            repeat(60) { block ->
                for (i in chunk.indices) {
                    val t = (block % 10 * chunk.size + i).toDouble() / SAMPLE_RATE
                    chunk[i] = (chord.sumOf { sin(2 * PI * it * t) } * 4500 * exp(-3 * t)).toInt().toShort()
                }
                val now = 7000L + block * 100
                when (detector.accept(chunk)) {
                    VoiceEvidence.CONFIRMED -> tempo.voice(now)
                    VoiceEvidence.ACCOMPANIED -> tempo.possibleVoice(now)
                    else -> Unit
                }
                assertFalse("Chord restarted scrolling at block $block", tempo.active(now))
            }
        }
    }

    @Test fun decodersCanChangeViewportWhileListening() {
        val directory = kotlinx.coroutines.runBlocking { SpeechModels.prepare(context, SpeechLanguage.EN) }
        val tracker = LyricsTracker("the morning sun is shining in the sky".split(" "), 0, 0..3)
        withSongDecoder(directory, tracker) { decoder ->
            val samples = ShortArray(CHUNK_SAMPLES)
            for (window in listOf(0..3, 1..5, 2..7, IntRange.EMPTY, 0..4)) {
                decoder.updateWindow(window)
                repeat(15) { decoder.accept(samples, samples.size) }
            }
        }
    }
}
