package ru.centhis.songbook

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import ru.centhis.songbook.reader.ScrollMetrics
import ru.centhis.songbook.reader.ScrollRecording
import ru.centhis.songbook.reader.ScrollRecordings
import ru.centhis.songbook.speech.CHUNK_SAMPLES

internal class DiagnosticApplication : SongbookApplication(), ScrollRecordings {
    override fun openRecording(language: String): ScrollRecording {
        val folder = File(noBackupFilesDir, "scroll-tests/${System.currentTimeMillis()}-$language")
        if (!folder.mkdirs()) throw IOException("Cannot create diagnostic session")
        return Capture(folder)
    }
}

internal class Capture(private val folder: File) : ScrollRecording {
    private val buffer = ByteBuffer.allocate(CHUNK_SAMPLES * 2).order(ByteOrder.LITTLE_ENDIAN)
    private val audio = folder.resolve("audio.pcm").outputStream().buffered()
    private val trace = try {
        folder.resolve("scroll.csv").bufferedWriter()
    } catch (error: IOException) {
        audio.close()
        throw error
    }
    private var chunks = 0

    override fun append(samples: ShortArray, metrics: ScrollMetrics) = with(metrics) {
        if (chunks % 10 == 0 && folder.usableSpace < 32L * 1024 * 1024) throw IOException("Insufficient free space")
        if (chunks == 0) {
            trace.write("chunk,time,evidence,supported,match,offset,rowTop,scrollY,height,pixelsPerWord,first,last,expected,speed,active,braking\n")
        }
        buffer.asShortBuffer().put(samples)
        audio.write(buffer.array())
        trace.write(listOf(chunks++, time, evidence, supported, match, offset, rowTop, scrollY, height,
            pixelsPerWord, window.first, window.last, expected, speed, active, braking)
            .joinToString(",", postfix = "\n") { it?.toString().orEmpty() })
        if (chunks % 10 == 0) {
            audio.flush()
            trace.flush()
        }
    }

    override fun close() {
        try {
            audio.close()
        } finally {
            trace.close()
        }
        if (chunks > 0) folder.resolve("complete").writeText(chunks.toString())
    }
}
