package ru.centhis.songbook.sync

import java.io.InputStream
import java.io.OutputStream

internal data class RemoteFile(
    val path: String,
    val id: String,
    val revision: String,
    val modified: Long,
    val size: Long,
    val hash: String,
)

internal enum class HashKind { DROPBOX, MD5 }

/** Blocking calls on the sync worker. A partial listing must throw, never look like a deletion. */
internal interface CloudStore {
    val accountKey: String
    val hashKind: HashKind
    fun list(): List<RemoteFile>
    fun download(file: RemoteFile, output: OutputStream)
    fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream): RemoteFile
    fun delete(file: RemoteFile)
}

internal val libraryFolders = setOf("songs", "chords", "ukuleleChords")
