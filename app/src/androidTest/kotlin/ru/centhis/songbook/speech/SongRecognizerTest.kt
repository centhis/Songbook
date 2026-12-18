package ru.centhis.songbook.speech

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker
import ru.centhis.songbook.reader.LyricTempo

/** Optional device test using a bundled model and PCM supplied by the test operator. */
class SongRecognizerTest {
    @Test fun followsRecordedSyntheticWords() {
        val arguments = InstrumentationRegistry.getArguments()
        val language = arguments.getString("songLanguage")
        val pcmPath = arguments.getString("songPcmPath")
        val lyrics = arguments.getString("songLyrics")
            ?: arguments.getString("songLyricsPath")?.let { File(it).readText() }
        assumeNotNull(language, pcmPath, lyrics)

        val words = requireNotNull(lyrics).trim().split(Regex("\\s+"))
        require(words.size >= 2) { "Supply at least two distinct spoken lyric words" }
        val pcm = File(requireNotNull(pcmPath)).readBytes()
        require(pcm.isNotEmpty() && pcm.size % Short.SIZE_BYTES == 0) { "Expected raw PCM16 samples" }
        val input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val tracker = LyricsTracker(words)
        val reported = mutableListOf<Int>()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = runBlocking { SpeechModels.prepare(context, SpeechLanguage.valueOf(requireNotNull(language))) }
        VoiceDetector(context.assets).use { detector ->
            val chunk = ShortArray(CHUNK_SAMPLES)
            var heard = false
            val paused = LyricTempo()
            paused.voice(0)
            paused.matched(0, 0, 0)
            paused.matched(1, 500, 0)
            paused.matched(2, 1000, 0)
            var now = 9000L
            assertTrue(!paused.active(now))
            repeat(2) {
                input.rewind()
                while (input.remaining() >= chunk.size) {
                    input.get(chunk)
                    now += 100
                    when (detector.accept(chunk)) {
                        VoiceEvidence.CONFIRMED -> {
                            heard = true
                            paused.voice(now)
                        }
                        VoiceEvidence.ACCOMPANIED -> paused.possibleVoice(now)
                        else -> Unit
                    }
                }
            }
            assertTrue("Audio alone did not resume scrolling", paused.active(now))
            // In a masked-voice sample, keep testing decoder output even
            // when YAMNet missed every vocal frame, as in the live reader.
            if (arguments.getString("songMasked") == "true") {
                Log.i("SongReplay", "Voice confirmed by classifier: $heard")
            } else {
                assertTrue("No voice detected", heard)
            }
            input.rewind()
        }
        val tempo = LyricTempo()
        tempo.voice(0)
        tempo.matched(0, 0, 0)
        tempo.matched(1, 500, 0)
        tempo.matched(2, 1000, 0)
        assertTrue(!tempo.active(9000))
        val expected = arguments.getString("songExpectedIndex")?.toInt() ?: words.lastIndex
        withSongDecoder(directory, tracker) { decoder ->
            val started = SystemClock.elapsedRealtime()
            val positions = mutableListOf<String>()
            val samples = ShortArray(CHUNK_SAMPLES)
            while (input.hasRemaining()) {
                val count = minOf(input.remaining(), samples.size)
                input.get(samples, 0, count)
                decoder.accept(samples, count)?.let {
                    if (reported.isEmpty()) {
                        val now = 9000L + input.position() * 1000L / SAMPLE_RATE
                        tempo.matched(it, now, 0)
                        assertTrue("First decoded word did not restart scrolling", tempo.advance(now + 20, 20.0, 1000) > 0)
                    }
                    reported.add(it)
                    positions.add("${input.position() / CHUNK_SAMPLES}:$it")
                }
            }
            Log.i("SongReplay", "processingMs=${SystemClock.elapsedRealtime() - started}, positions=$positions")
            assertTrue("No positions reported during streaming: $reported", reported.isNotEmpty())
            decoder.finish()?.let(reported::add)
        }
        assertTrue("Recognition did not reach $expected: $reported", expected in reported)
    }
}
