package ru.centhis.songbook.sync

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.TestFile

class LibrarySyncTest {
    @get:Rule val temp = TemporaryFolder()
    private val library by lazy { SongLibrary(TestFile(temp.root)) }
    private val path = "songs/Исполнитель/Песня/text.txt"
    private val local get() = temp.root.resolve(path)
    private val cloud = MemoryCloud()
    private val history = SyncHistory()

    private fun write(text: String, time: Long) {
        requireNotNull(local.parentFile).mkdirs()
        local.writeText(text)
        assertTrue(local.setLastModified(time))
    }

    private fun sync(decide: (Conflict) -> Choice = { error("Unexpected conflict $it") }) =
        runBlocking { LibrarySync(library, cloud, history).run { decide(it) } }

    @Test fun sameLengthEditsAndRepeatedSync() {
        write("Am", 1000)
        cloud.put(path, "Dm", 2000)
        assertEquals(1, sync().downloaded)
        assertEquals("Dm", local.readText())
        assertEquals(SyncReport(0, 0, 0, 0), sync())
        cloud.put(path, "Em", 3000)
        assertEquals(1, sync().downloaded)
        write("G7", 4000)
        assertEquals(1, sync().uploaded)
        assertEquals("G7", cloud.contents[path])
        assertEquals(4000L, cloud.dates[path])
    }

    @Test fun firstSyncMergesThenPropagatesDeletionBothWays() {
        write("Am", 1000)
        val chord = "chords/Am.gif"
        cloud.put(chord, "diagram", 2000)
        assertEquals(SyncReport(1, 1, 0, 0), sync())
        assertTrue(local.delete())
        cloud.contents.remove(chord)
        assertEquals(2, sync().deleted)
        assertTrue(cloud.contents.isEmpty())
        assertFalse(temp.root.resolve(chord).exists())
        assertTrue(library.chords.isDirectory)
        cloud.put(path, "new", 2000)
        assertEquals(1, sync().downloaded)
        cloud.contents.clear()
        assertEquals(1, sync().deleted)
        assertFalse(temp.root.resolve("songs/Исполнитель").exists())
        assertTrue(library.songs.isDirectory)
    }

    @Test fun deleteVersusEditAsksAndSkipKeepsHistory() {
        write("Am", 1000)
        sync()
        assertTrue(local.delete())
        cloud.put(path, "Dm", 2000)
        assertEquals(1, sync {
            assertEquals(Conflict(path, null, 2000), it)
            Choice.SKIP
        }.skipped)
        assertFalse(local.exists())
        assertEquals(1, sync { Choice.REMOTE }.downloaded)
        cloud.contents.clear()
        write("Em", 3000)
        assertEquals(1, sync {
            assertEquals(Conflict(path, 3000, null), it)
            Choice.LOCAL
        }.uploaded)
        assertEquals("Em", cloud.contents[path])
        assertTrue(local.delete())
        cloud.put(path, "F", 4000)
        assertEquals(1, sync { Choice.LOCAL }.deleted)
    }

    @Test fun tiedOrMissingTimeRequiresDecisionForDifferentContent() {
        write("Am", 2000)
        cloud.put(path, "Dm", 2000)
        assertEquals(1, sync { Choice.SKIP }.skipped)
        assertEquals("Am", local.readText())
        cloud.put(path, "G", 0)
        assertEquals(1, sync { Choice.LOCAL }.uploaded)
        cloud.put(path, "Am", 0)
        assertEquals(SyncReport(0, 0, 0, 0), sync())
    }

    @Test fun failedListingsAndCorruptDownloadsCannotRemoveOriginal() {
        write("Am", 1000)
        sync()
        cloud.contents.clear()
        cloud.listFailed = true
        assertThrows(IOException::class.java) { sync() }
        cloud.listFailed = false
        cloud.put(path, "G7", 2000)
        cloud.corrupt = true
        assertThrows(IOException::class.java) { sync() }
        assertEquals("Am", local.readText())
        cloud.corrupt = false
        assertEquals(1, sync().downloaded)
    }

    @Test fun rejectsDuplicateAndEscapingPathsBeforeMutation() {
        write("Am", 1000)
        cloud.put(path, "A", 2000)
        cloud.put(path.uppercase().replace("SONGS", "songs"), "B", 3000)
        assertThrows(IOException::class.java) { sync() }
        cloud.contents.clear()
        cloud.put("songs/../outside.txt", "B", 3000)
        assertThrows(IOException::class.java) { sync() }
        assertEquals("Am", local.readText())
        assertFalse(temp.root.resolve("outside.txt").exists())
    }

    @Test fun preservesDestinationFolderCasingWhenMergingNewSongs() {
        write("Am", 1000)
        val other = "songs/исполнитель/Другая/text.txt"
        cloud.put(other, "F", 2000)
        assertEquals(SyncReport(1, 1, 0, 0), sync())
        assertEquals("Am", cloud.contents["songs/исполнитель/Песня/text.txt"])
        assertEquals("F", temp.root.resolve("songs/Исполнитель/Другая/text.txt").readText())
        assertEquals(SyncReport(0, 0, 0, 0), sync())
    }

    @Test fun rechecksLocalFileAfterConflictPrompt() {
        write("Am", 1000)
        cloud.put(path, "Em", 1000)
        assertThrows(IOException::class.java) {
            sync {
                write("F7", 3000)
                Choice.REMOTE
            }
        }
        assertEquals("F7", local.readText())
    }

    @Test fun distinctProvidersShareActualEditTimeButNotDeletions() {
        cloud.put(path, "Am", 1000)
        sync()
        val second = MemoryCloud(HashKind.DROPBOX)
        val other = SyncHistory(downloads = history.downloads)
        fun exchange() = runBlocking { LibrarySync(library, second, other).run { error("Conflict") } }
        assertEquals(1, exchange().uploaded)
        assertEquals(1000L, second.dates[path])
        second.put(path, "G7", 2000)
        assertEquals(1, exchange().downloaded)
        assertEquals(1, sync().uploaded)
        assertEquals(2000L, cloud.dates[path])
        assertEquals(1, runBlocking {
            LibrarySync(library, MemoryCloud(), SyncHistory()).run { error("Conflict") }.uploaded
        })
    }

    @Test fun dropboxDigestUsesFourMiBBlocksAndHandlesEmptyFiles() {
        fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
        val block = ByteArray(4194304) { it.toByte() }
        val tail = byteArrayOf(1, 2)
        for (data in listOf(byteArrayOf(), block, block + tail)) {
            val parts = when (data.size) {
                0 -> byteArrayOf()
                block.size -> sha(block)
                else -> sha(block) + sha(tail)
            }
            val digest = ContentHash(HashKind.DROPBOX)
            data.inputStream().copyTo(digest, 12583)
            assertEquals(sha(parts).toHexString(), digest.finish())
        }
    }

    private class MemoryCloud(override val hashKind: HashKind = HashKind.MD5) : CloudStore {
        override val accountKey = "test"
        val contents = mutableMapOf<String, String>()
        val dates = mutableMapOf<String, Long>()
        var listFailed = false
        var corrupt = false

        fun put(path: String, content: String, time: Long): RemoteFile {
            contents[path] = content
            dates[path] = time
            return metadata(path)
        }

        private fun metadata(path: String): RemoteFile {
            val bytes = contents.getValue(path).encodeToByteArray()
            return RemoteFile(path, path, "rev", dates.getValue(path), bytes.size.toLong(),
                bytes.inputStream().fingerprint(hashKind))
        }

        override fun list(): List<RemoteFile> {
            if (listFailed) throw IOException("Interrupted listing")
            return contents.keys.map(::metadata)
        }

        override fun download(file: RemoteFile, output: OutputStream) {
            output.write((if (corrupt) "xx" else contents.getValue(file.path)).encodeToByteArray())
        }

        override fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream) =
            put(path, input.readBytes().decodeToString(), modified)

        override fun delete(file: RemoteFile) {
            contents.remove(file.path)
        }
    }
}
