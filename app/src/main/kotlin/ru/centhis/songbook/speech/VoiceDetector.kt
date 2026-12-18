package ru.centhis.songbook.speech

import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import org.tensorflow.lite.Interpreter

internal enum class VoiceEvidence { NONE, WEAK, ACCOMPANIED, CONFIRMED }

/** YAMNet runs on overlapping microphone windows, independently of Vosk's vocabulary. */
internal class VoiceDetector(assets: AssetManager) : AutoCloseable {
    private val model = assets.openFd("speech-models/yamnet.tflite").use { fd ->
        fd.createInputStream().channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }
    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(1))
    private val samples = FloatArray(interpreter.getInputTensor(0).numElements())
    private val input = ByteBuffer.allocateDirect(samples.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    private val scores = ByteBuffer.allocateDirect(interpreter.getOutputTensor(0).numBytes()).order(ByteOrder.nativeOrder())
    private var pending = 0
    private var previous = false

    fun accept(chunk: ShortArray): VoiceEvidence {
        val offset = samples.size - chunk.size
        samples.copyInto(samples, 0, chunk.size)
        for (i in chunk.indices) samples[offset + i] = chunk[i] / 32768f
        if (++pending < 2) return VoiceEvidence.NONE
        pending = 0
        input.rewind()
        input.asFloatBuffer().put(samples)
        scores.rewind()
        interpreter.run(input, scores)
        // Class IDs from the label file embedded in the pinned model.
        val vocal = VOICE_CLASSES.maxOf { scores.getFloat(it * Float.SIZE_BYTES) }
        val detected = vocal >= 0.08f
        val confirmed = vocal >= 0.35f || (detected && previous)
        previous = detected
        return when {
            confirmed -> VoiceEvidence.CONFIRMED
            // A weak vocal score needs supporting evidence from music or Vosk.
            vocal >= 3f / 256 && scores.getFloat(MUSIC * Float.SIZE_BYTES) >= 0.5f -> VoiceEvidence.ACCOMPANIED
            vocal >= 3f / 256 -> VoiceEvidence.WEAK
            else -> VoiceEvidence.NONE
        }
    }

    override fun close() = interpreter.close()

    private companion object {
        const val MUSIC = 132
        // Speech, child speech, singing through humming, vocal music.
        val VOICE_CLASSES = intArrayOf(0, 1, 24, 25, 26, 27, 28, 29, 30, 31, 32, 249)
    }
}
