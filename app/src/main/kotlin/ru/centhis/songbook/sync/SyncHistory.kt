// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

// The provider may set the local mtime to the download time. Preserve the actual edit
// time across both clouds only while the local timestamp and contents still match.
internal data class DownloadStamp(val written: Long, val edited: Long, val md5: String)

internal class SyncHistory(
    val common: MutableMap<String, String> = mutableMapOf(),
    val downloads: MutableMap<String, DownloadStamp> = mutableMapOf(),
)

internal fun key(value: String) =
    MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).toHexString()

/** No paths, account names or file contents. Never restore deletion history on a new device. */
internal class HistoryFiles(directory: File, root: String, account: String) {
    private val stamps = AtomicFile(File(directory, "dates-${key(root)}"))
    private val baseline = AtomicFile(File(directory, "sync-${key(root + "\u0000" + account)}"))

    fun load() = SyncHistory(
        baseline.read { readUTF() },
        stamps.read { DownloadStamp(readLong(), readLong(), readUTF()) },
    )

    fun save(history: SyncHistory) {
        stamps.write(history.downloads) {
            writeLong(it.written)
            writeLong(it.edited)
            writeUTF(it.md5)
        }
        baseline.write(history.common) { writeUTF(it) }
    }

    private fun <T> AtomicFile.read(value: DataInputStream.() -> T): MutableMap<String, T> {
        val entries = mutableMapOf<String, T>()
        if (baseFile.exists()) DataInputStream(openRead().buffered()).use { input ->
            repeat(input.readInt()) { entries[input.readUTF()] = input.value() }
        }
        return entries
    }

    private fun <T> AtomicFile.write(entries: Map<String, T>, value: DataOutputStream.(T) -> Unit) {
        val stream = startWrite()
        try {
            val output = DataOutputStream(stream.buffered())
            output.writeInt(entries.size)
            for ((path, record) in entries) {
                output.writeUTF(path)
                output.value(record)
            }
            output.flush()
            finishWrite(stream)
        } catch (failure: Throwable) {
            failWrite(stream)
            throw failure
        }
    }
}
