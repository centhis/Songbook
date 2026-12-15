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
        library.songs.resolve("notes.json").createNewFile()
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
        val cache = temp.newFolder("cache")
        val directory = library.importSong("AC/DC", "Song", "Am\nline\n", cache)
        assertEquals(temp.root.resolve("songs/ACDC/Song"), directory)
        assertEquals("Am\nline\n\n", directory.resolve("text.txt").readText())
        assertTrue(cache.listFiles()!!.isEmpty())
        assertTrue(runCatching { library.importSong("..", "song", "", cache) }
            .exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun clearEmptiesTheWholePrivateDirectoryAndKeepsItsRoot() = runBlocking {
        val files = temp.newFolder("files")
        files.resolve("songs/artist/song").mkdirs()
        files.resolve("songs/artist/song/text.txt").writeText("Am")
        files.resolve("chords").mkdir()
        val outside = temp.newFile("preferences")
        SongLibrary(files).clearCache()
        assertTrue(files.isDirectory && files.listFiles()!!.isEmpty())
        assertTrue(outside.exists())
    }
}
