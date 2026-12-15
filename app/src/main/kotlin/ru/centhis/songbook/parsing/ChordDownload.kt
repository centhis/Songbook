package ru.centhis.songbook.parsing

import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

fun chordCacheFile(url: String, directory: File): File {
    val filename = url.substringAfterLast('/').substringAfterLast('\\')
    require(filename.isNotEmpty() && filename != "." && filename != "..")
    return File(directory, filename)
}

suspend fun downloadChord(url: String, directory: File, staging: File): File = withContext(Dispatchers.IO) {
    val file = chordCacheFile(url, directory)
    if (file.isFile) return@withContext file

    directory.mkdirs()
    val temporaryFile = File.createTempFile(".chord-", ".tmp", staging)
    try {
        val connection = URL(url).openConnection().apply {
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        connection.getInputStream().use { input ->
            temporaryFile.outputStream().use { output -> input.copyTo(output) }
        }
        ensureActive()
        Files.move(temporaryFile.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        file
    } finally {
        temporaryFile.delete()
    }
}
