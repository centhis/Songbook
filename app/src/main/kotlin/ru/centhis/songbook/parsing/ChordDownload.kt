package ru.centhis.songbook.parsing

import java.io.File
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import ru.centhis.songbook.data.LibraryFile

fun chordCacheFile(url: String, directory: LibraryFile): LibraryFile {
    val filename = url.substringAfterLast('/').substringAfterLast('\\')
    require(filename.isNotEmpty() && filename != "." && filename != "..")
    return directory.resolve(filename)
}

suspend fun downloadChord(url: String, directory: LibraryFile, staging: File): LibraryFile = withContext(Dispatchers.IO) {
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
        file.write { out -> temporaryFile.inputStream().use { it.copyTo(out) } }
        file
    } finally {
        temporaryFile.delete()
    }
}
