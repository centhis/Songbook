// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateApkTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = ByteArray(160_000) { it.toByte() }
    private val release = Release("1.5.1", "", "", bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes).toByteString().hex())

    @Test fun verifiesDownloadAndRechecksCachedBytes() = runBlocking {
        val target = temp.newFile()
        val progress = mutableListOf<Int>()
        copyApk(bytes.inputStream(), target, release, progress::add)
        assertEquals(100, progress.last())
        assertTrue(progress.size > 1 && progress == progress.sorted())
        assertArrayEquals(bytes, target.readBytes())
        target.inputStream().use { copyApk(it, null, release) {} }
    }

    @Test fun rejectsTruncationOverflowAndChangedBytes() {
        for (bad in listOf(bytes.copyOf(12), bytes.copyOf(bytes.size + 1), bytes.copyOf().also { it[1] = 42 })) {
            assertThrows(InvalidApk::class.java) {
                runBlocking { copyApk(bad.inputStream(), temp.newFile(), release) {} }
            }
        }
    }
}
