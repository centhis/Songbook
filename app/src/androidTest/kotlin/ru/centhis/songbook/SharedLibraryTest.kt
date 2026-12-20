// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences

class SharedLibraryTest {
    @Test fun importAndExternalChangesRemainVisibleAfterReopening() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = LibraryLocation.selected(context)
        assumeTrue("Select a folder in Songbook Debug first", tree != null)
        assertTrue(context.contentResolver.persistedUriPermissions.any {
            it.uri == tree && it.isReadPermission && it.isWritePermission
        })
        val library = SongLibrary.from(context)
        val name = "StorageTest-${UUID.randomUUID()}"
        val artist = library.songs.resolve(name)
        try {
            val song = library.importSong(name, "Песня", "Am\nтекст")
            val reopened = SongLibrary.from(context)
            val entry = reopened.artists().single { it.name == name }
            val item = reopened.tracks(entry).single()
            val directory = reopened.file(item)
            val text = song.resolve("text.txt")
            assertEquals("Am\nтекст\n", directory.resolve("text.txt").readText())
            text.writeText("Dm\nправка\n")
            assertThrows(IOException::class.java) {
                text.write { out -> out.write(1); throw IOException("interrupted") }
            }
            assertEquals("Dm\nправка\n", text.readText())
            SongPreferences.load(directory).putInt("fsSong", 18)
            assertEquals(18, SongPreferences.load(directory).getInt("fsSong", 0))
            song.resolve("ukulele.txt").writeText("C")
            assertTrue(reopened.tracks(entry).single().isUkulele)
            song.delete()
            assertTrue(reopened.tracks(entry).isEmpty())
        } finally {
            if (artist.isDirectory) artist.delete()
        }
    }
}
