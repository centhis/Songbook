// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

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

suspend fun downloadChord(url: String, directory: LibraryFile): LibraryFile = withContext(Dispatchers.IO) {
    val file = chordCacheFile(url, directory)
    if (file.isFile) return@withContext file

    directory.mkdirs()
    val connection = URL(url).openConnection().apply {
        connectTimeout = 15_000
        readTimeout = 15_000
    }
    connection.getInputStream().use { input ->
        file.write { output ->
            input.copyTo(output)
            ensureActive()
        }
    }
    file
}
