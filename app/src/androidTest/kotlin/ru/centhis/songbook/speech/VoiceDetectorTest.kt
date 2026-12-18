package ru.centhis.songbook.speech

import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker

class VoiceDetectorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun silenceAndPluckedChordDoNotStartVoice() {
        VoiceDetector(context.assets).use { detector ->
            val chunk = ShortArray(CHUNK_SAMPLES)
            repeat(20) { assertFalse(detector.accept(chunk) == VoiceEvidence.CONFIRMED) }
            val chord = listOf(82.41, 123.47, 164.81, 196.0, 246.94, 329.63)
            repeat(60) { block ->
                for (i in chunk.indices) {
                    val t = (block % 10 * chunk.size + i).toDouble() / SAMPLE_RATE
                    chunk[i] = (chord.sumOf { sin(2 * PI * it * t) } * 4500 * exp(-3 * t)).toInt().toShort()
                }
                assertFalse(detector.accept(chunk) == VoiceEvidence.CONFIRMED)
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
