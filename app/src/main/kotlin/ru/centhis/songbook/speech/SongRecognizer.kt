package ru.centhis.songbook.speech

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.sun.jna.NativeLibrary
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import ru.centhis.songbook.reader.BassCut
import ru.centhis.songbook.reader.LyricsTracker
import ru.centhis.songbook.reader.PerformancePosition
import ru.centhis.songbook.reader.VocalSignal

internal class SongRecognizer(private val assets: AssetManager) {
    @SuppressLint("MissingPermission") // The reader requests RECORD_AUDIO before starting a session.
    suspend fun listen(
        directory: File,
        tracker: LyricsTracker,
        visible: () -> IntRange,
        expectedWord: () -> Double?,
        onReady: () -> Unit,
        onSamples: (suspend (ShortArray, VoiceEvidence, Boolean, Int?) -> Unit)? = null,
        onVoice: (confirmed: Boolean) -> Unit,
        onWord: (Int) -> Unit
    ): Unit = microphone.withLock {
        withContext(Dispatchers.IO) {
            VoiceDetector(assets).use { voice ->
                withSongDecoder(directory, tracker) { decoder ->
                    ensureActive()
                    val minimum = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                    )
                    if (minimum <= 0) throw IOException("Unsupported microphone format: $minimum")
                    val recorder = AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                        .setAudioFormat(AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                        .setBufferSizeInBytes(maxOf(minimum, CHUNK_SAMPLES * Short.SIZE_BYTES * 10))
                        .build()
                    try {
                        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                            throw IOException("Microphone initialization failed")
                        }
                        ensureActive()
                        recorder.startRecording()
                        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                            throw IOException("Microphone start failed")
                        }
                        withContext(Dispatchers.Main.immediate) { onReady() }
                        val samples = ShortArray(CHUNK_SAMPLES)
                        var received = 0
                        var speechChunksLeft = 0
                        while (true) {
                            ensureActive()
                            // Polling a nonblocking read lets cancellation release the microphone promptly.
                            val count = recorder.read(
                                samples, received, samples.size - received, AudioRecord.READ_NON_BLOCKING
                            )
                            if (count < 0) throw IOException("Microphone read failed: $count")
                            received += count
                            if (received == samples.size) {
                                decoder.updateWindow(visible())
                                val index = decoder.accept(samples, received, expectedWord())
                                if (decoder.heardWords) speechChunksLeft = 2 * SAMPLE_RATE / CHUNK_SAMPLES
                                else if (speechChunksLeft > 0) speechChunksLeft--
                                val evidence = voice.accept(samples)
                                // Low scores in a quiet room can look like masked vocals.
                                // Require music or a recent non-empty Vosk hypothesis.
                                val confirmed = evidence == VoiceEvidence.CONFIRMED
                                val supported = evidence == VoiceEvidence.ACCOMPANIED ||
                                    evidence == VoiceEvidence.WEAK && speechChunksLeft > 0
                                if (confirmed || supported) {
                                    withContext(Dispatchers.Main.immediate) { onVoice(confirmed) }
                                }
                                if (index != null) withContext(Dispatchers.Main.immediate) { onWord(index) }
                                onSamples?.invoke(samples, evidence, supported, index)
                                received = 0
                            } else {
                                delay(20)
                            }
                        }
                    } finally {
                        try {
                            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                        } finally {
                            recorder.release()
                        }
                    }
                }
            }
        }
    }

    private companion object {
        // A restarted reader session waits for the cancelled session to release its microphone.
        val microphone = Mutex()
    }
}

internal const val SAMPLE_RATE = 16_000
internal const val CHUNK_SAMPLES = SAMPLE_RATE / 10

internal inline fun <T> withSongDecoder(directory: File, tracker: LyricsTracker, block: (SongDecoder) -> T): T {
    LibVosk.setLogLevel(LogLevel.WARNINGS)
    Model(directory.absolutePath).use { model ->
        val native = NativeLibrary.getInstance("vosk")
        val grammar = if (directory.resolve("graph/HCLr.fst").isFile) SongGrammar(model, native) else null
        val initial = grammar?.build(tracker)
        val recognizer = { if (initial == null) Recognizer(model, SAMPLE_RATE.toFloat())
            else Recognizer(model, SAMPLE_RATE.toFloat(), initial) }
        recognizer().use { original ->
            val primary = SpeechStream(original, tracker, native)
            if (grammar == null) return block(SongDecoder(primary, null, null, null))
            recognizer().use { filtered ->
                val secondary = SpeechStream(filtered, tracker.independentTracker(), native)
                recognizer().use { highPass ->
                    val treble = SpeechStream(highPass, tracker.independentTracker(), native)
                    return block(SongDecoder(primary, secondary, treble, grammar))
                }
            }
        }
    }
}

internal class SongGrammar(private val model: Model, native: NativeLibrary) {
    private val findWord = native.getFunction("vosk_model_find_word")
    private val known = mutableMapOf<String, Boolean>()

    fun build(tracker: LyricsTracker): String? {
        val phrases = tracker.grammar().filter { phrase ->
            phrase.isNotBlank() && phrase.split(' ').all { word ->
                known.getOrPut(word) { findWord.invokeInt(arrayOf(model.pointer, word)) > 0 }
            }
        }
        return if ("[unk]" in phrases && phrases.size > 1) JSONArray(phrases).toString() else null
    }
}

internal class SongDecoder(
    private val original: SpeechStream,
    private val filtered: SpeechStream?,
    private val highPass: SpeechStream?,
    private val grammar: SongGrammar?,
) {
    private var position = PerformancePosition(original.tracker.startIndex)

    fun updateWindow(visible: IntRange) {
        if (visible == original.tracker.window) return
        val tracker = original.tracker.inWindow(visible, position.cursor)
        if (position.cursor !in visible) position = PerformancePosition(tracker.startIndex)
        val vocabulary = grammar?.build(tracker)
        // Change the matching range immediately. Stagger decoder boundaries so
        // at least one channel can still finish a word crossing the screen edge.
        original.update(tracker, vocabulary, 0)
        filtered?.update(tracker.independentTracker(), vocabulary, 6)
        highPass?.update(tracker.independentTracker(), vocabulary, 12)
    }

    val heardWords: Boolean
        get() = original.heardWords || filtered?.heardWords == true || highPass?.heardWords == true

    private val signal = VocalSignal()
    private val bassCut = BassCut(SAMPLE_RATE)
    private val buffer = ShortArray(CHUNK_SAMPLES)

    fun accept(samples: ShortArray, count: Int, expectedWord: Double? = null): Int? {
        original.tracker.expectedWord = expectedWord
        filtered?.tracker?.expectedWord = expectedWord
        highPass?.tracker?.expectedWord = expectedWord
        val main = original.accept(samples, count)
        val size = if (filtered == null) 0 else signal.process(samples, count, buffer)
        val alternative = if (size > 0) filtered?.accept(buffer, size) else null
        if (highPass != null) bassCut.process(samples, count, buffer)
        return merge(main, alternative, highPass?.accept(buffer, count))
    }

    private fun merge(main: Int?, vocal: Int?, treble: Int?): Int? {
        val previous = position.cursor
        val useVocal = vocal != null && (vocal > previous || treble == null)
        val alternative = if (useVocal) vocal else treble
        val stream = if (useVocal) filtered else highPass
        val index = position.update(
            main, alternative,
            main != null && main == original.tracker.confirmedPosition,
            alternative != null && alternative == stream?.tracker?.confirmedPosition,
        ) ?: return null
        original.tracker.follow(index, index < previous)
        filtered?.tracker?.follow(index, index < previous)
        highPass?.tracker?.follow(index, index < previous)
        return index
    }

    fun finish(): Int? = merge(original.finish(), filtered?.finish(), highPass?.finish())
}

internal class SpeechStream(
    private val recognizer: Recognizer,
    var tracker: LyricsTracker,
    native: NativeLibrary,
) {
    var heardWords = false
        private set
    private var pending: String? = null
    private var countdown = 0

    fun update(next: LyricsTracker, grammar: String?, delayChunks: Int) {
        tracker = next
        if (pending == null) countdown = delayChunks
        pending = grammar
    }

    private fun applyGrammar(finalized: Boolean) {
        val grammar = pending ?: return
        if (!finalized) recognizer.finalResult
        recognizer.setGrammar(grammar)
        previousPartial = null
        pending = null
    }

    // Java's boolean wrapper discards the C API's -1 decoding-error return value.
    private val acceptWaveform = native.getFunction("vosk_recognizer_accept_waveform_s")
    private var previousPartial: String? = null

    fun accept(samples: ShortArray, count: Int): Int? {
        heardWords = false
        if (pending != null && countdown-- <= 0) applyGrammar(false)
        return when (val status = acceptWaveform.invokeInt(arrayOf(recognizer.pointer, samples, count))) {
            0 -> report(recognizer.partialResult, false)
            1 -> report(recognizer.result, true).also { applyGrammar(true) }
            else -> throw IOException("Speech decoding failed: $status")
        }
    }

    fun finish(): Int? = report(recognizer.finalResult, true)

    private fun report(result: String, isFinal: Boolean): Int? {
        val text = JSONObject(result).getString(if (isFinal) "text" else "partial")
        if (!isFinal && previousPartial == text) return null
        previousPartial = if (isFinal) null else text
        heardWords = text.replace("[unk]", "").isNotBlank()
        return tracker.accept(text, isFinal)
    }
}
