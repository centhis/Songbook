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
        output.rewind()
        interpreter.run(samples, output)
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
        // Hysteresis prevents rapid class changes around the decision boundary.
        vocal = logits[0] / sum >= if (vocal) C.sustainThreshold else C.voiceThreshold
        val label = when {
            vocal -> Sound.SINGING
            logits[1] >= logits[2] -> Sound.INSTRUMENT
            else -> Sound.NOISE
        }
        return Classification(label, logits[label.ordinal] / sum)
    }

    override fun close() = interpreter.close()
}
