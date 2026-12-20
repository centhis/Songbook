// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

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

    @Test fun retiredDiagramHistoryNeverDeletesOrUploadsFiles() {
        write("Am", 1000)
        val legacy = temp.newFolder("chords").resolve("C.gif")
        legacy.writeText("cached")
        history.common[key("chords/c.gif")] = "old"
        assertEquals(SyncReport(1, 0, 0, 0), sync())
        assertEquals("cached", legacy.readText())
        assertEquals(setOf(path), cloud.contents.keys)
        assertEquals(setOf(key(path.lowercase())), history.common.keys)
    }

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
        val recording = "songs/Artist/Title/song.mp3"
        cloud.put(recording, "recording", 2000)
        assertEquals(SyncReport(1, 1, 0, 0), sync())
        assertTrue(local.delete())
        cloud.contents.remove(recording)
        assertEquals(2, sync().deleted)
        assertTrue(cloud.contents.isEmpty())
        assertFalse(temp.root.resolve(recording).exists())
        assertTrue(library.songs.isDirectory)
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

    @Test fun progressTracksEveryPathIncludingUnchangedAndSkippedFiles() {
        write("Am", 1000)
        cloud.put(path, "Dm", 1000)
        cloud.put("songs/Am.gif", "diagram", 2000)
        val events = mutableListOf<SyncProgress>()
        fun exchange() = runBlocking {
            LibrarySync(library, cloud, history, events::add).run { Choice.SKIP }
        }
        assertEquals(SyncReport(0, 1, 0, 1), exchange())
        assertEquals(listOf(SyncStage.LOCAL_LIST, SyncStage.CLOUD_LIST, SyncStage.CHECK,
            SyncStage.CHECK, SyncStage.DOWNLOAD, SyncStage.SAVING), events.map { it.stage })
        assertEquals(SyncProgress(SyncStage.DOWNLOAD, 1, 2, "songs/Am.gif"), events[4])
        assertEquals(SyncProgress(SyncStage.SAVING, 2, 2), events.last())
        events.clear()
        exchange()
        assertEquals(listOf(0, 1), events.filter { it.stage == SyncStage.CHECK }.map { it.completed })
        assertFalse(events.any { it.stage == SyncStage.DOWNLOAD })
    }

    @Test fun failedTransferDoesNotAdvanceProgress() {
        cloud.put(path, "Dm", 1000)
        cloud.corrupt = true
        val events = mutableListOf<SyncProgress>()
        assertThrows(IOException::class.java) {
            runBlocking { LibrarySync(library, cloud, history, events::add).run { error("Conflict") } }
        }
        assertEquals(SyncProgress(SyncStage.DOWNLOAD, 0, 1, path), events.last())
        assertTrue(history.common.isEmpty())
    }

    @Test fun androidNamesRoundTripWithoutRenamingCloudEntries() {
        val original = "songs/Артист/Кто виноват?/a:b.txt"
        val safe = "songs/Артист/Кто виноват_/a_b.txt"
        cloud.put(original, "first", 1000)
        assertEquals(1, sync().downloaded)
        val file = temp.root.resolve(safe)
        assertEquals("first", file.readText())
        assertEquals(SyncReport(0, 0, 0, 0), sync())
        file.writeText("local")
        assertTrue(file.setLastModified(3000))
        file.resolveSibling("new.mp3").writeText("audio")
        assertEquals(2, sync().uploaded)
        assertEquals("local", cloud.contents[original])
        assertEquals("audio", cloud.contents["songs/Артист/Кто виноват?/new.mp3"])
        assertFalse(cloud.contents.containsKey(safe))
        cloud.put(original, "remote", 5000)
        assertEquals(1, sync().downloaded)
        assertEquals("remote", file.readText())
        assertTrue(file.delete())
        assertEquals(1, sync().deleted)
        assertFalse(cloud.contents.containsKey(original))
    }

    @Test fun ambiguousFoldersAreSkippedWithoutDeletingOrMerging() {
        val first = "songs/A/title?/a.txt"
        val second = "songs/A/title*/b.txt"
        cloud.put(first, "A", 1000)
        sync()
        cloud.put(second, "B", 2000)
        cloud.put("songs/C.gif", "diagram", 3000)
        val report = sync()
        assertEquals(2, report.skipped)
        assertEquals(setOf(first, second), report.blocked.toSet())
        assertEquals(1, report.downloaded)
        assertFalse(temp.root.resolve("songs/A/title_/b.txt").exists())
        cloud.contents.remove(second)
        cloud.contents.remove(first)
        assertEquals(1, sync().deleted)
    }

    @Test fun existingUnrelatedUnderscoreFileIsNeverOverwritten() {
        val original = "songs/A?.gif"
        val existing = temp.root.resolve("songs/A_.gif")
        requireNotNull(existing.parentFile).mkdirs()
        existing.writeText("local")
        cloud.put(original, "remote", existing.lastModified() + 10000)
        assertEquals(listOf(original), sync().blocked)
        assertEquals("local", existing.readText())
        assertEquals(mapOf(original to "remote"), cloud.contents)
    }

    @Test fun independentTransfersOverlapButNeverExceedThree() {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        val ready = java.util.concurrent.CountDownLatch(3)
        val events = mutableListOf<SyncProgress>()
        repeat(12) { cloud.put("songs/A/S/$it.txt", "file$it", 1000) }
        val delayed = object : CloudStore by cloud {
            override fun download(file: RemoteFile, output: OutputStream) {
                val count = active.incrementAndGet()
                peak.updateAndGet { maxOf(count, it) }
                ready.countDown()
                assertTrue(ready.await(3, java.util.concurrent.TimeUnit.SECONDS))
                cloud.download(file, output)
                active.decrementAndGet()
            }
        }
        val report = runBlocking {
            LibrarySync(library, delayed, history, events::add).run { error("Conflict") }
        }
        assertEquals(3, peak.get())
        assertEquals(12, report.downloaded)
        assertEquals(12, history.downloads.size)
        assertTrue(events.zipWithNext().all { (a, b) -> a.completed <= b.completed })
        assertEquals(12, events.last().completed)
        assertEquals(SyncReport(0, 0, 0, 0), sync())
    }

    @Test fun failureDrainsStartedUploadsAndPreservesOnlySuccessfulHistory() {
        val started = java.util.concurrent.CountDownLatch(3)
        val failed = "songs/A/0.txt"
        val events = mutableListOf<SyncProgress>()
        repeat(3) {
            val file = temp.root.resolve("songs/A/$it.txt")
            requireNotNull(file.parentFile).mkdirs()
            file.writeText("text$it")
        }
        val partial = object : CloudStore by cloud {
            override fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream): RemoteFile {
                started.countDown()
                assertTrue(started.await(3, java.util.concurrent.TimeUnit.SECONDS))
                if (path == failed) throw IOException("Failed upload")
                return synchronized(cloud) { cloud.upload(path, previous, modified, size, input) }
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking { LibrarySync(library, partial, history, events::add).run { error("Conflict") } }
        }
        assertEquals(failed, events.last().path)
        assertEquals(2, history.common.size)
        assertEquals(1, sync().uploaded)
    }

    @Test fun conflictsWaitForInFlightTransfers() {
        cloud.put("songs/A.gif", "A", 1000)
        cloud.put("songs/B.gif", "B", 1000)
        sync()
        cloud.contents.remove("songs/B.gif")
        temp.root.resolve("songs/B.gif").writeText("new")
        cloud.put("songs/A.gif", "updated", 2000)
        val inFlight = java.util.concurrent.atomic.AtomicBoolean()
        val delayed = object : CloudStore by cloud {
            override fun download(file: RemoteFile, output: OutputStream) {
                inFlight.set(true)
                try { cloud.download(file, output) } finally { inFlight.set(false) }
            }
        }
        val report = runBlocking {
            LibrarySync(library, delayed, history).run {
                assertFalse(inFlight.get())
                Choice.SKIP
            }
        }
        assertEquals(SyncReport(0, 1, 0, 1), report)
    }

    @Test fun timeoutRestartsDownloadWithFreshStagingFile() {
        cloud.put(path, "complete", 1000)
        var attempts = 0
        val flaky = object : CloudStore by cloud {
            override fun download(file: RemoteFile, output: OutputStream) {
                if (++attempts == 1) {
                    output.write("partial".encodeToByteArray())
                    throw java.net.SocketTimeoutException()
                }
                cloud.download(file, output)
            }
        }
        val report = runBlocking { LibrarySync(library, flaky, history).run { error("Conflict") } }
        assertEquals(2, attempts)
        assertEquals("complete", local.readText())
        assertEquals(1, report.downloaded)
    }

    @Test fun uploadTimeoutNeverReplaysAnAmbiguousWrite() {
        write("Am", 1000)
        var attempts = 0
        val flaky = object : CloudStore by cloud {
            override fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream): RemoteFile {
                attempts++
                cloud.upload(path, previous, modified, size, input)
                throw java.net.SocketTimeoutException()
            }
        }
        assertThrows(java.net.SocketTimeoutException::class.java) {
            runBlocking { LibrarySync(library, flaky, history).run { error("Conflict") } }
        }
        assertEquals(1, attempts)
        assertTrue(history.common.isEmpty())
        assertEquals(SyncReport(0, 0, 0, 0), sync())
    }

    private class MemoryCloud(override val hashKind: HashKind = HashKind.MD5) : CloudStore {
        override val accountKey = "test"
        val contents = mutableMapOf<String, String>()
        val dates = mutableMapOf<String, Long>()
        var listFailed = false
        var corrupt = false

        @Synchronized fun put(path: String, content: String, time: Long): RemoteFile {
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
