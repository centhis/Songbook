// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import android.os.Process
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.centhis.songbook.reader.LyricLanguage
import ru.centhis.songbook.reader.LyricTempo
import ru.centhis.songbook.reader.PerformanceScore
import ru.centhis.songbook.reader.PrintedLine
import ru.centhis.songbook.reader.ScoreLayout
import ru.centhis.songbook.reader.ScrollConfig
import ru.centhis.songbook.reader.ScrollMotor

/** Offline, accelerated sample-clock replay using production native libraries and a deterministic viewport. */
internal class Replay {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "scroll-replay")
    private val data = JSONObject(folder.resolve("song.json").readText())
    private val words = data.getJSONArray("words")
    val lyrics = List(words.length()) { words.getString(it) }
    val language = SpeechLanguage.valueOf(data.getString("language"))
    val model = runBlocking { SpeechModels.prepare(context, language) }
    val height = data.getInt("height")
    val document = data.getInt("document")
    private val geometry = data.getJSONArray("lines")
    val rows = List(geometry.length()) {
        val line = geometry.getJSONArray(it)
        PrintedLine(line.getInt(0)..line.getInt(1), line.getInt(2), line.getInt(3))
    }
    val layout = ScoreLayout(rows, document)
    var y = 0
    private var time = 0L
    private val output = StringBuilder("ms,scroll,predicted,match,speed,state,processingUs,cpuMs\n")

    fun run(name: String, advance: (Long) -> Int, analyze: (ShortArray, Long) -> String) {
        val samples = ShortArray(CHUNK_SAMPLES)
        val bytes = ByteBuffer.wrap(folder.resolve("audio.pcm").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val pcm = bytes.asShortBuffer()
        val cpu = Process.getElapsedCpuTime()
        while (pcm.remaining() >= samples.size) {
            pcm.get(samples)
            val end = time + ScrollConfig.blockMs
            while (time < end) {
                time = minOf(end, time + 16)
                y = (y + advance(time)).coerceIn(0, maxOf(0, document - height))
            }
            val before = SystemClock.elapsedRealtimeNanos()
            val result = analyze(samples, time)
            val micros = (SystemClock.elapsedRealtimeNanos() - before) / 1000
            output.append("$time,$y,$result,$micros,${Process.getElapsedCpuTime() - cpu}\n")
        }
        check(time > 0)
        folder.resolve("$name.csv").writeText(output.toString())
    }
}

class SongRecognizerTest {
    @Test fun replay() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("scrollReplay") == "true")
        val r = Replay()
        val score = PerformanceScore(r.lyrics, LyricLanguage.valueOf(r.language.name))
        val tempo = LyricTempo(score, 0)
        val motor = ScrollMotor()
        withAnalyzer(r.context.assets, r.model, tempo) { analyzer ->
            var frame = tempo.step(0, null, emptyList())
            r.run("current", { motor.advance(it, frame, r.layout, score, r.y, r.height) }) { samples, time ->
                frame = analyzer.process(samples).frame
                check(frame.time == time)
                "${frame.predicted},${frame.match?.index ?: ""},${motor.speed},${frame.state}"
            }
        }
    }
}
