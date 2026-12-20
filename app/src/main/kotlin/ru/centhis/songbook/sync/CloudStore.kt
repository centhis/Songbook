// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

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

/**
 * A partial listing must throw, never look like a deletion. After listing, independent
 * uploads and downloads may overlap. Deletions and the next listing run exclusively.
 */
internal interface CloudStore {
    val accountKey: String
    val hashKind: HashKind
    fun list(): List<RemoteFile>
    fun download(file: RemoteFile, output: OutputStream)
    fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream): RemoteFile
    fun delete(file: RemoteFile)
}

internal val libraryFolders = setOf("songs", "chords", "ukuleleChords")
