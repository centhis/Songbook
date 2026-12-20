// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal class TestFile(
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
        return TestFile(next, this)
    }

    override fun children(): List<LibraryFile> {
        if (!isDirectory) return emptyList()
        val entries = file.listFiles() ?: throw IOException("Cannot list $file")
        return entries.filterNot { Files.isSymbolicLink(it.toPath()) }.map { TestFile(it, this) }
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
