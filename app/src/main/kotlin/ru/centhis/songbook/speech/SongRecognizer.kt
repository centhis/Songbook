// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.sun.jna.NativeLibrary
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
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
import ru.centhis.songbook.reader.Hypothesis
import ru.centhis.songbook.reader.LyricTempo
import ru.centhis.songbook.reader.Motion
import ru.centhis.songbook.reader.PerformanceFrame
import ru.centhis.songbook.reader.ScrollConfig as C
import ru.centhis.songbook.reader.SongVocabulary
import ru.centhis.songbook.reader.Sound
import ru.centhis.songbook.reader.VocalSignal

internal class SongRecognizer(private val context: Context) {
    suspend fun listen(
        language: SpeechLanguage,
        tempo: LyricTempo,
        onReady: () -> Unit,
        onSamples: suspend (ShortArray, Analysis) -> Unit,
    ): Unit = microphone.withLock {
        withContext(Dispatchers.IO) {
            // Start capturing on the user's tap, including during first-use extraction.
            // Bounded FIFO, no disk spool. Cancelling the reader releases the mic
            // even while the native model constructor is still running.
            val blocks = Channel<ShortArray>((C.startupBufferMs / C.blockMs).toInt())
            val input = launch { capture(blocks, onReady) }
            try {
                val directory = SpeechModels.prepare(context, language)
                ensureActive()
                withAnalyzer(context.assets, directory, tempo) { analyzer ->
                    for (samples in blocks) {
                        ensureActive()
                        onSamples(samples, analyzer.process(samples))
                    }
                }
            } finally {
                input.cancel()
                blocks.cancel()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun capture(blocks: Channel<ShortArray>, onReady: () -> Unit) {
        currentCoroutineContext().ensureActive()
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
            .setBufferSizeInBytes(maxOf(minimum, CHUNK_SAMPLES * Short.SIZE_BYTES * C.micBufferBlocks))
            .build()
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IOException("Microphone initialization failed")
            }
            currentCoroutineContext().ensureActive()
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Microphone start failed")
            }
            withContext(Dispatchers.Main.immediate) { onReady() }
            var samples = ShortArray(CHUNK_SAMPLES)
            var received = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                // Polling a nonblocking read lets cancellation release the microphone promptly.
                val count = recorder.read(
                    samples, received, samples.size - received, AudioRecord.READ_NON_BLOCKING
                )
                if (count < 0) throw IOException("Microphone read failed: $count")
                received += count
                if (received == samples.size) {
                    blocks.send(samples)
                    samples = ShortArray(CHUNK_SAMPLES)
                    received = 0
                } else {
                    delay(C.micPollMs)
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

    private companion object {
        val microphone = Mutex()
    }
}

internal const val SAMPLE_RATE = C.sampleRate
internal const val CHUNK_SAMPLES = SAMPLE_RATE * C.blockMs.toInt() / 1000

internal data class Analysis(val frame: PerformanceFrame, val raw: List<Hypothesis?>)

internal inline fun <T> withAnalyzer(
    assets: AssetManager, directory: File, tempo: LyricTempo, block: (SongAnalyzer) -> T,
): T {
    LibVosk.setLogLevel(LogLevel.WARNINGS)
    VoiceDetector(assets).use { voice ->
        Model(directory.absolutePath).use { model ->
            val native = NativeLibrary.getInstance("vosk")
            val grammar = SongGrammar(model, native, tempo.score.words)
            val initial = grammar.build(tempo.window)
            val open = { if (initial == null) Recognizer(model, SAMPLE_RATE.toFloat())
                else Recognizer(model, SAMPLE_RATE.toFloat(), initial) }
            open().use { original ->
                open().use { filtered ->
                    open().use { treble ->
                        val streams = listOf(original, filtered, treble).map { SpeechStream(it, native) }
                        return block(SongAnalyzer(voice, tempo, streams, grammar))
                    }
                }
            }
        }
    }
}

internal class SongGrammar(private val model: Model, native: NativeLibrary, private val words: List<String>) {
    private val findWord = native.getFunction("vosk_model_find_word")
    private val known = mutableMapOf<String, Boolean>()

    fun build(window: IntRange): String? {
        val phrases = SongVocabulary(words, window).grammar().filter { phrase ->
            phrase.isNotBlank() && phrase.split(' ').all { word ->
                known.getOrPut(word) { findWord.invokeInt(arrayOf(model.pointer, word)) > 0 }
            }
        }
        return if ("[unk]" in phrases && phrases.size > 1) JSONArray(phrases).toString() else null
    }
}

/** Single sample-clock path for both the microphone and instrumented PCM playback. */
internal class SongAnalyzer(
    private val detector: VoiceDetector,
    private val tempo: LyricTempo,
    private val streams: List<SpeechStream>,
    private val grammar: SongGrammar,
) {
    private val signal = VocalSignal()
    private val bassCut = BassCut(SAMPLE_RATE)
    private val buffer = ShortArray(CHUNK_SAMPLES)
    private var window = tempo.window
    private var samplesRead = 0L
    private var paused = false

    fun process(samples: ShortArray): Analysis {
        require(samples.size == CHUNK_SAMPLES)
        samplesRead += samples.size
        val time = samplesRead * 1000 / SAMPLE_RATE
        val voice = detector.accept(samples)
        if (paused && voice?.sound == Sound.SINGING) {
            // Flush guitar-only partials once per break, never on short fluctuations.
            streams.forEach { it.reset() }
            paused = false
        }
        if (window != tempo.window) {
            window = tempo.window
            grammar.build(window)?.let { phrases ->
                streams.forEachIndexed { channel, stream -> stream.update(phrases, channel * C.staggerMs / C.blockMs) }
            }
        }
        val main = streams[0].accept(samples, samples.size)
        val size = signal.process(samples, samples.size, buffer)
        val filtered = streams[1].accept(buffer, size)
        bassCut.process(samples, samples.size, buffer)
        val high = streams[2].accept(buffer, samples.size)
        val raw = listOf(main, filtered, high)
        val frame = tempo.step(time, voice, raw)
        if (frame.state == Motion.PAUSED && voice != null && voice.sound != Sound.SINGING) paused = true
        return Analysis(frame, raw)
    }
}

internal class SpeechStream(private val recognizer: Recognizer, native: NativeLibrary) {
    private var pending: String? = null
    private var countdown = 0L
    private var previous: String? = null
    private val acceptWaveform = native.getFunction("vosk_recognizer_accept_waveform_s")

    fun update(grammar: String, delay: Long) {
        if (pending == null) countdown = delay
        pending = grammar
    }

    fun reset() {
        recognizer.reset()
        previous = null
    }

    fun accept(samples: ShortArray, count: Int): Hypothesis? {
        pending?.let { grammar ->
            if (countdown-- <= 0) {
                recognizer.finalResult
                recognizer.setGrammar(grammar)
                previous = null
                pending = null
            }
        }
        val final = when (val result = acceptWaveform.invokeInt(arrayOf(recognizer.pointer, samples, count))) {
            0 -> false
            1 -> true
            else -> throw IOException("Speech decoding failed: $result")
        }
        val text = if (final) JSONObject(recognizer.result).getString("text")
            else JSONObject(recognizer.partialResult).getString("partial")
        if (!final && text == previous) return null
        previous = if (final) null else text
        return Hypothesis(text, final)
    }
}
