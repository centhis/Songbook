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
            while (input.remaining() >= chunk.size) {
                input.get(chunk)
                if (detector.accept(chunk) == VoiceEvidence.CONFIRMED) heard = true
            }
            // In a masked-voice sample, keep testing decoder output even
            // when YAMNet missed every vocal frame, as in the live reader.
            if (arguments.getString("songMasked") == "true") {
                Log.i("SongReplay", "Voice confirmed by classifier: $heard")
            } else {
                assertTrue("No voice detected", heard)
            }
            input.rewind()
        }
        val expected = arguments.getString("songExpectedIndex")?.toInt() ?: words.lastIndex
        withSongDecoder(directory, tracker) { decoder ->
            val started = SystemClock.elapsedRealtime()
            val positions = mutableListOf<String>()
            val samples = ShortArray(CHUNK_SAMPLES)
            while (input.hasRemaining()) {
                val count = minOf(input.remaining(), samples.size)
                input.get(samples, 0, count)
                decoder.accept(samples, count)?.let {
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
