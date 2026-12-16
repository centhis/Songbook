package ru.centhis.songbook.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SongLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun catalogPreservesOrderingAndArtistAvailability() = runBlocking {
        val library = SongLibrary(temp.root)
        assertTrue(library.artists().isEmpty())
        val first = temp.newFolder("songs", "Bravo", "One")
        first.resolve("text.txt").writeText("Am")
        first.resolve("song.mp3").createNewFile()
        temp.newFolder("songs", "Bravo", "Two").resolve("ukulele.txt").createNewFile()
        temp.newFolder("songs", "alpha", "Track").resolve("track.mp3").createNewFile()
        library.songs.resolve("notes.json").writeText("")
        val artists = library.artists()
        assertEquals(listOf("alpha", "Bravo"), artists.map { it.name })
        assertTrue(artists.first().isMp3)
        assertFalse(artists.last().isMp3)
        assertTrue(artists.last().isGuitar && artists.last().isUkulele)
        val tracks = library.tracks(artists.last())
        assertEquals(listOf("One", "Two"), tracks.map { it.name })
        assertTrue(tracks.first().isMp3 && tracks.first().isGuitar)
        assertTrue(tracks.last().isUkulele)
    }

    @Test fun importKeepsLineBreaksAndStaysInsideTheLibrary() = runBlocking {
        val library = SongLibrary(temp.root)
        val directory = library.importSong("AC/DC", "Song", "Am\nline\n")
        assertEquals(temp.root.resolve("songs/ACDC/Song"), java.io.File(directory.path))
        assertEquals("Am\nline\n\n", directory.resolve("text.txt").readText())
        assertTrue(runCatching { library.importSong("..", "song", "") }
            .exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun migrationCopiesOnlyLibraryFoldersAndCanResume() = runBlocking<Unit> {
        val original = SongLibrary(temp.newFolder("private"))
        val target = SongLibrary(temp.newFolder("selected"))
        original.root.resolve("profileInstalled").writeText("private")
        original.importSong("Band", "One", "Am")
        original.chords.mkdirs()
        original.chords.resolve("Am.gif").writeText("chord")
        target.root.resolve("notes.txt").writeText("unrelated")
        target.prepare()
        original.copyTo(target)
        original.copyTo(target)
        assertEquals("Am\n", target.songs.descendant("Band/One/text.txt").readText())
        assertEquals("chord", target.chords.resolve("Am.gif").readText())
        assertFalse(target.root.resolve("profileInstalled").exists())
        assertEquals("unrelated", target.root.resolve("notes.txt").readText())
        assertEquals(2, target.files().count())
        assertNull(target.managedFile("notes.txt"))
        assertNull(target.managedFile("songs/../notes.txt"))
        assertThrows(IllegalArgumentException::class.java) { target.file(originalItem(original)) }
    }

    private fun originalItem(library: SongLibrary) = Item("Band", library.songs.resolve("Band").path, "folder")

    @Test fun conflictKeepsBothCopies() = runBlocking {
        val original = SongLibrary(temp.newFolder("private"))
        val target = SongLibrary(temp.newFolder("selected"))
        original.importSong("Band", "One", "Am")
        original.importSong("Other", "Two", "Em")
        target.importSong("Band", "One", "Dm")
        assertThrows(LibraryConflict::class.java) { original.copyTo(target) }
        assertEquals("Am\n", original.songs.descendant("Band/One/text.txt").readText())
        assertFalse(target.songs.resolve("Other").exists())
        assertEquals("Dm\n", target.songs.descendant("Band/One/text.txt").readText())
    }

    @Test fun failedWriteLeavesCurrentTextIntact() {
        val file = SongLibrary(temp.root).root.resolve("existing.txt")
        file.writeText("before")
        assertThrows(java.io.IOException::class.java) {
            file.write { it.write(1); throw java.io.IOException("interrupted") }
        }
        assertEquals("before", file.readText())
    }
}
