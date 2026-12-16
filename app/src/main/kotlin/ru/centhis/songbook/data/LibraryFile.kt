package ru.centhis.songbook.data

import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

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

internal class PrivateFile(
    private val file: File,
    override val parentFile: LibraryFile? = null
) : LibraryFile(file.absolutePath, file.name) {
    override val uri get() = if (isFile) Uri.fromFile(file) else null
    override val isDirectory get() = file.isDirectory
    override val isFile get() = file.isFile
    override val size get() = file.length()
    override val modified get() = file.lastModified()
    override fun child(name: String): LibraryFile {
        val next = file.resolve(name)
        require(!Files.isSymbolicLink(next.toPath()))
        return PrivateFile(next, this)
    }

    override fun children(): List<LibraryFile> {
        if (!isDirectory) return emptyList()
        val entries = file.listFiles() ?: throw IOException("Cannot list $file")
        return entries.filterNot { Files.isSymbolicLink(it.toPath()) }.map { PrivateFile(it, this) }
    }

    override fun mkdirs() { Files.createDirectories(file.toPath()) }
    override fun inputStream() = file.inputStream()
    override fun write(replace: Boolean, copy: (OutputStream) -> Unit) {
        val temp = File.createTempFile(".song-", ".tmp", file.parentFile)
        try {
            temp.outputStream().use(copy)
            if (replace) Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            else Files.move(temp.toPath(), file.toPath())
        } finally {
            temp.delete()
        }
    }
    override fun delete() {
        children().forEach { it.delete() }
        Files.deleteIfExists(file.toPath())
    }
}
