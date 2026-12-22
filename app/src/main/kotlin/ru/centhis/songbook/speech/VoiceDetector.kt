// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.sqrt
import org.tensorflow.lite.Interpreter
import ru.centhis.songbook.reader.Classification
import ru.centhis.songbook.reader.ScrollConfig as C
import ru.centhis.songbook.reader.Sound

/** The trained head consumes unit-normalised, zero-point corrected YAMNet embeddings. */
internal class VoiceDetector(assets: AssetManager) : AutoCloseable {
    private val model = assets.openFd("speech-models/yamnet.tflite").use { fd ->
        fd.createInputStream().channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }
    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(1))
    private val samples = FloatArray(interpreter.getInputTensor(0).numElements())
    private val quieter = FloatArray(samples.size)
    private val features = interpreter.getOutputTensor(0)
    private val zero = features.quantizationParams().zeroPoint
    private val output = ByteBuffer.allocateDirect(features.numBytes()).order(ByteOrder.nativeOrder())
    private val weights = assets.open("speech-models/vocal-head.bin").use {
        ByteBuffer.wrap(it.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    }
    private val logits = DoubleArray(Sound.entries.size)
    private var pending = 0L
    private var vocal = false

    init {
        check(features.name().endsWith("layer28/reduce_mean"))
        check(weights.limit() == (features.numElements() + 1) * logits.size)
    }

    fun accept(chunk: ShortArray): Classification? {
        val offset = samples.size - chunk.size
        samples.copyInto(samples, 0, chunk.size)
        for (i in chunk.indices) samples[offset + i] = chunk[i] / 32768f
        pending += C.blockMs
        if (pending < C.analysisMs) return null
        pending = 0
        val threshold = if (vocal) C.sustainThreshold else C.voiceThreshold
        val original = classify(samples, threshold)
        // The quantized embeddings are sensitive to microphone gain. Retry
        // ambiguous non-instrument windows without touching Vosk's PCM or
        // counting a second inference as a second acoustic observation.
        val result = if (original.sound == Sound.NOISE && logits[Sound.INSTRUMENT.ordinal] < C.retryMaxInstrument &&
            attenuateWindow(samples, quieter)
        ) {
            classify(quieter, threshold).takeIf { it.sound == Sound.SINGING } ?: original
        } else original
        vocal = result.sound == Sound.SINGING
        return result
    }

    private fun classify(input: FloatArray, threshold: Double): Classification {
        output.rewind()
        interpreter.run(input, output)
        var norm = 0.0
        logits.fill(0.0)
        for (i in 0 until output.capacity()) {
            val x = (output.get(i) - zero).toDouble()
            norm += x * x
            for (j in logits.indices) logits[j] += x * weights[i * logits.size + j]
        }
        norm = sqrt(norm).coerceAtLeast(1.0)
        for (j in logits.indices) {
            logits[j] = exp(logits[j] / norm + weights[output.capacity() * logits.size + j])
        }
        val sum = logits.sum()
        for (j in logits.indices) logits[j] /= sum
        val label = when {
            logits[0] >= threshold -> Sound.SINGING
            logits[1] >= logits[2] -> Sound.INSTRUMENT
            else -> Sound.NOISE
        }
        return Classification(label, logits[label.ordinal])
    }

    override fun close() = interpreter.close()
}

/** Only reduce gain. Quiet rooms and digital silence must never be boosted. */
internal fun attenuateWindow(input: FloatArray, output: FloatArray): Boolean {
    val rms = sqrt(input.sumOf { it.toDouble() * it } / input.size)
    if (rms <= C.retryRms) return false
    val gain = (C.retryRms / rms).toFloat()
    for (i in input.indices) output[i] = input[i] * gain
    return true
}
