// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.net.Uri
import java.io.InputStream
import java.io.OutputStream

/** A path within one library. All I/O, including metadata queries, runs on a worker thread. */
abstract class LibraryFile(val path: String, val name: String) {
    abstract val parentFile: LibraryFile?
    abstract val uri: Uri?
    abstract val isDirectory: Boolean
    abstract val isFile: Boolean
    abstract val size: Long
    abstract val modified: Long
    abstract fun children(): List<LibraryFile>
    abstract fun mkdirs()
    abstract fun inputStream(): InputStream
    abstract fun write(replace: Boolean = true, copy: (OutputStream) -> Unit)
    abstract fun delete()
    protected abstract fun child(name: String): LibraryFile

    fun resolve(component: String): LibraryFile {
        require(component.isNotEmpty() && component != "." && component != ".." &&
            '/' !in component && '\u0000' !in component)
        return child(component)
    }

    fun descendant(relative: String): LibraryFile =
        relative.split('/').fold(this) { current, name -> current.resolve(name) }

    fun exists() = isFile || isDirectory
    fun readSong() = inputStream().use(Song::read)
    fun readText() = inputStream().bufferedReader().use { it.readText() }
    fun writeText(text: String) = write { it.write(text.encodeToByteArray()) }
    fun files(): Sequence<LibraryFile> = sequence {
        for (file in children()) {
            if (file.isDirectory) yieldAll(file.files()) else if (file.isFile) yield(file)
        }
    }
}
