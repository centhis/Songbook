// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Dropbox hashes the concatenated SHA-256 digests of successive 4 MiB blocks. */
internal class ContentHash(private val kind: HashKind, private val destination: OutputStream? = null) : OutputStream() {
    private val digest = MessageDigest.getInstance(if (kind == HashKind.MD5) "MD5" else "SHA-256")
    private val block = if (kind == HashKind.DROPBOX) MessageDigest.getInstance("SHA-256") else null
    private var pending = 0
    var size = 0L
        private set

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(bytes: ByteArray, off: Int, len: Int) {
        destination?.write(bytes, off, len)
        size += len
        if (block == null) {
            digest.update(bytes, off, len)
            return
        }
        var pos = off
        while (pos < off + len) {
            val count = minOf(off + len - pos, BLOCK_SIZE - pending)
            block.update(bytes, pos, count)
            pending += count
            pos += count
            if (pending == BLOCK_SIZE) {
                digest.update(block.digest())
                pending = 0
            }
        }
    }

    fun finish(): String {
        if (pending > 0) digest.update(requireNotNull(block).digest())
        return digest.digest().toHexString()
    }

    private companion object {
        const val BLOCK_SIZE = 4 * 1024 * 1024
    }
}

internal fun InputStream.fingerprint(kind: HashKind): String = use {
    val hash = ContentHash(kind)
    copyTo(hash, 64 * 1024)
    hash.finish()
}
