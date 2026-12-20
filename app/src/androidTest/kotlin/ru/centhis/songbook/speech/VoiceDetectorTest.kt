// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.reader.LyricLanguage
import ru.centhis.songbook.reader.LyricTempo
import ru.centhis.songbook.reader.Motion
import ru.centhis.songbook.reader.PerformanceScore
import ru.centhis.songbook.reader.Sound

class VoiceDetectorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun silenceAndInferenceCadence() {
        VoiceDetector(context.assets).use { detector ->
            val samples = ShortArray(CHUNK_SAMPLES)
            repeat(20) {
                assertEquals(null, detector.accept(samples))
                assertEquals(Sound.NOISE, detector.accept(samples)?.sound)
            }
        }
    }

    @Test fun allBundledModelsOpenWithoutStartingTheMicrophone() {
        for (language in SpeechLanguage.entries) {
            val directory = runBlocking { SpeechModels.prepare(context, language) }
            val lyrics = listOf("sing", "a", "song", "песня", "поет", "bonjour")
            val pace = LyricTempo(PerformanceScore(lyrics, LyricLanguage.valueOf(language.name)), 0)
            withAnalyzer(context.assets, directory, pace) { analyzer ->
                repeat(15) {
                    val result = analyzer.process(ShortArray(CHUNK_SAMPLES))
                    assertEquals(Motion.WAITING, result.frame.state)
                    assertTrue(result.raw.size == 3)
                }
            }
        }
    }
}
