package ru.centhis.songbook.speech

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker

/** Optional device test using a bundled model and synthetic PCM supplied by the test operator. */
class SongRecognizerTest {
    @Test fun followsRecordedSyntheticWords() {
        val arguments = InstrumentationRegistry.getArguments()
        val language = arguments.getString("songLanguage")
        val pcmPath = arguments.getString("songPcmPath")
        val lyrics = arguments.getString("songLyrics")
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
        withSongDecoder(directory, tracker) { decoder ->
            val samples = ShortArray(CHUNK_SAMPLES)
            while (input.hasRemaining()) {
                val count = minOf(input.remaining(), samples.size)
                input.get(samples, 0, count)
                decoder.accept(samples, count)?.let(reported::add)
            }
            assertTrue("No positions reported during streaming: $reported", reported.isNotEmpty())
            decoder.finish()?.let(reported::add)
        }
        assertTrue("Recognition did not reach ${words.lastIndex}: $reported", words.lastIndex in reported)
    }
}
