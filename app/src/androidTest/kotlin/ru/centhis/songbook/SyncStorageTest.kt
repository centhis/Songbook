// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import androidx.test.platform.app.InstrumentationRegistry
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.sync.*

class SyncStorageTest {
    @Test fun downloadedEditTimeSurvivesReopeningTheSelectedTree() =
        checkRoundTrip("songs/Тест/Песня/text.txt")

    @Test fun incompatibleCloudNamesSurviveReopeningTheSelectedTree() =
        checkRoundTrip("songs/Тест/Песня?/a:b.txt", "songs/Тест/Песня_/a_b.txt")

    private fun checkRoundTrip(path: String, localPath: String = path) = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(LibraryLocation.available(context))
        val name = "SyncTest-${UUID.randomUUID()}"
        val root = LibraryLocation.root(context).resolve(name)
        val state = context.noBackupFilesDir.resolve(name)
        var editTime = 1000L
        var text = "Am"
        var deleted = false
        val cloud = object : CloudStore {
            override val accountKey = "test"
            override val hashKind = HashKind.DROPBOX
            override fun list() = listOf(RemoteFile(path, "test", editTime.toString(), editTime,
                text.encodeToByteArray().size.toLong(), text.byteInputStream().fingerprint(hashKind)))
            override fun download(file: RemoteFile, output: OutputStream) = output.write(text.encodeToByteArray())
            override fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream) =
                error("Download time must not win")
            override fun delete(file: RemoteFile) {
                assertEquals(path, file.path)
                deleted = true
            }
        }
        suspend fun sync(): SyncReport {
            val history = HistoryFiles(state, root.path, cloud.accountKey)
            val snapshot = history.load()
            val library = SongLibrary(LibraryLocation.root(context).resolve(name))
            val report = LibrarySync(library, cloud, snapshot).run { error("Unexpected conflict") }
            history.save(snapshot)
            return report
        }
        try {
            state.mkdir()
            root.mkdirs()
            SongLibrary(root).prepare()
            assertEquals(1, sync().downloaded)
            assertEquals(0, sync().downloaded)
            text = "Dm"
            editTime = 2000L
            assertEquals(1, sync().downloaded)
            assertEquals(text, root.descendant(localPath).readText())
            assertTrue(HistoryFiles(state, root.path, "another-account").load().common.isEmpty())
            assertTrue(HistoryFiles(state, "another-root", cloud.accountKey).load().common.isEmpty())
            root.descendant(localPath).delete()
            assertEquals(1, sync().deleted)
            assertTrue(deleted)
        } finally {
            if (root.isDirectory) root.delete()
            state.deleteRecursively()
        }
    }
}
