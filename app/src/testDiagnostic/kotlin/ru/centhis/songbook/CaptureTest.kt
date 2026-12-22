// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.reader.ScrollMetrics
import ru.centhis.songbook.reader.Hypothesis
import ru.centhis.songbook.speech.Analysis
import ru.centhis.songbook.speech.CHUNK_SAMPLES
import ru.centhis.songbook.reader.LyricLanguage
import ru.centhis.songbook.reader.LyricTempo
import ru.centhis.songbook.reader.PerformanceScore

class CaptureTest {
    @Test fun audioAndMetricsShareChunkNumbersAndCloseTogether() {
        val folder = Files.createTempDirectory("scroll-test").toFile()
        try {
            val data = ShortArray(CHUNK_SAMPLES) { 0x1234 }
            Capture(folder).use { capture ->
                val tempo = LyricTempo(PerformanceScore(listOf("song"), LyricLanguage.EN), 0)
                repeat(12) { i ->
                    val raw = listOf(Hypothesis("song", false), null, Hypothesis("[unk]", true))
                    val analysis = Analysis(tempo.step(i * 100L, null, emptyList()), raw)
                    capture.append(data, ScrollMetrics(analysis, 0, 1000, 0.0))
                }
                assertTrue(!folder.resolve("complete").exists())
            }
            val bytes = folder.resolve("audio.pcm").readBytes()
            assertEquals(12 * CHUNK_SAMPLES * 2, bytes.size)
            assertEquals(0x34, bytes[0].toInt())
            assertEquals(0x12, bytes[1].toInt())
            val rows = folder.resolve("scroll.csv").readLines()
            assertEquals(13, rows.size)
            assertEquals("11", rows.last().substringBefore(','))
            assertEquals(rows.first().split(',').size, rows.last().split(',').size)
            assertTrue(rows.last().endsWith(",4660.0,1,0,0"))
            assertTrue(rows.none { "song" in it })
            assertEquals("12", folder.resolve("complete").readText())
        } finally {
            folder.deleteRecursively()
        }
    }
}
