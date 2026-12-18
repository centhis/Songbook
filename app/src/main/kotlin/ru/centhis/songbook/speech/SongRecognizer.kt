package ru.centhis.songbook.speech

import android.annotation.SuppressLint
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
import ru.centhis.songbook.reader.LyricsTracker

class SongRecognizer {
    @SuppressLint("MissingPermission") // The reader requests RECORD_AUDIO before starting a session.
    suspend fun listen(
        directory: File,
        tracker: LyricsTracker,
        onReady: () -> Unit,
        onWord: (Int) -> Unit
    ): Unit = microphone.withLock {
        withContext(Dispatchers.IO) {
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
                    .setBufferSizeInBytes(maxOf(minimum, CHUNK_SAMPLES * Short.SIZE_BYTES * 4))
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
                    while (true) {
                        ensureActive()
                        // Polling a nonblocking read lets cancellation release the microphone promptly.
                        val count = recorder.read(
                            samples, received, samples.size - received, AudioRecord.READ_NON_BLOCKING
                        )
                        if (count < 0) throw IOException("Microphone read failed: $count")
                        received += count
                        if (received == samples.size) {
                            val index = decoder.accept(samples, received)
                            if (index != null) withContext(Dispatchers.Main.immediate) { onWord(index) }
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
        val grammar = if (directory.resolve("graph/HCLr.fst").isFile) {
            // The C API provides a vocabulary lookup omitted by the Android Java binding.
            // Avoid handing Vosk an empty or unknown-only grammar.
            val findWord = native.getFunction("vosk_model_find_word")
            val known = mutableMapOf<String, Boolean>()
            val phrases = tracker.grammar().filter { phrase ->
                phrase.isNotBlank() && phrase.split(' ').all { word ->
                    known.getOrPut(word) { findWord.invokeInt(arrayOf(model.pointer, word)) > 0 }
                }
            }
            if ("[unk]" in phrases && phrases.any { it != "[unk]" }) JSONArray(phrases).toString() else null
        } else null
        val recognizer = if (grammar == null) Recognizer(model, SAMPLE_RATE.toFloat())
            else Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
        recognizer.use {
            return block(SongDecoder(it, tracker, native))
        }
    }
}

internal class SongDecoder(
    private val recognizer: Recognizer,
    private val tracker: LyricsTracker,
    native: NativeLibrary
) {
    // Java's boolean wrapper discards the C API's -1 decoding-error return value.
    private val acceptWaveform = native.getFunction("vosk_recognizer_accept_waveform_s")
    private var previousPartial: String? = null
    private var lastReported: Int? = null

    fun accept(samples: ShortArray, count: Int): Int? = when (
        val status = acceptWaveform.invokeInt(arrayOf(recognizer.pointer, samples, count))
    ) {
        0 -> report(recognizer.partialResult, false)
        1 -> report(recognizer.result, true)
        else -> throw IOException("Speech decoding failed: $status")
    }

    fun finish(): Int? = report(recognizer.finalResult, true)

    private fun report(result: String, isFinal: Boolean): Int? {
        val text = JSONObject(result).getString(if (isFinal) "text" else "partial")
        if (!isFinal && previousPartial == text) return null
        previousPartial = if (isFinal) null else text
        val index = tracker.accept(text, isFinal) ?: return null
        if (index == lastReported) return null
        lastReported = index
        return index
    }
}
