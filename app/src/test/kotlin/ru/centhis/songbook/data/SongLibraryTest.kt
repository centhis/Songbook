// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SongLibraryTest {
    private fun library(root: java.io.File) = SongLibrary(TestFile(root))
    @get:Rule val temp = TemporaryFolder()

    @Test fun catalogPreservesOrderingAndOnlyReportsAvailabilityForTracks() = runBlocking {
        val library = library(temp.root)
        assertTrue(library.artists().isEmpty())
        val first = temp.newFolder("songs", "Bravo", "One")
        first.resolve("text.txt").writeText("Am")
        first.resolve("song.mp3").createNewFile()
        temp.newFolder("songs", "Bravo", "Two").resolve("ukulele.txt").createNewFile()
        temp.newFolder("songs", "alpha", "Track").resolve("track.mp3").createNewFile()
        library.songs.resolve("notes.json").writeText("")
        val artists = library.artists()
        assertEquals(listOf("alpha", "Bravo"), artists.map { it.name })
        assertTrue(artists.none { it.isMp3 || it.isGuitar || it.isUkulele })
        val tracks = library.tracks(artists.last())
        assertEquals(listOf("One", "Two"), tracks.map { it.name })
        assertTrue(tracks.first().isMp3 && tracks.first().isGuitar)
        assertTrue(tracks.last().isUkulele)
    }

    @Test fun songCountUsesOnlySongFoldersWithTextsInTheSelectedLibrary() = runBlocking {
        val selected = library(temp.newFolder("selected"))
        val other = library(temp.newFolder("other"))
        other.importSong("А", "Вечер", "Текст")
        selected.prepare()
        assertEquals(0, selected.songCount())

        val both = selected.importSong("А", "Вечер", "Текст")
        both.resolve("ukulele.txt").writeText("Второй вариант")
        val ukulele = selected.songs.descendant("Б/Вечер").apply { mkdirs() }
        ukulele.resolve("ukulele.txt").writeText("Другой исполнитель")
        selected.songs.descendant("А/Минус").apply {
            mkdirs()
            resolve("song.mp3").writeText("audio")
            resolve("songPrefs.json").writeText("{}")
        }
        selected.songs.descendant("А/Заметки").apply {
            mkdirs()
            resolve("notes.txt").writeText("Заметка")
        }
        assertEquals(2, selected.songCount())

        both.resolve("ukulele.txt").delete()
        assertEquals(2, selected.songCount())
        both.resolve("text.txt").delete()
        assertEquals(1, selected.songCount())
        ukulele.delete()
        assertEquals(0, selected.songCount())
    }

    @Test fun importKeepsLineBreaksAndStaysInsideTheLibrary() = runBlocking {
        val library = library(temp.root)
        val directory = library.importSong("AC/DC", "Song", "Am\nline\n")
        assertEquals(temp.root.resolve("songs/ACDC/Song"), java.io.File(directory.path))
        assertEquals("Am\nline\n\n", directory.resolve("text.txt").readText())
        assertTrue(runCatching { library.importSong("..", "song", "") }
            .exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun importSupportsPunctuationWithoutOverwritingAnotherSongOnNameCollision() = runBlocking {
        val selected = library(temp.root)
        val directory = selected.importSong("Группа?", "Песня: часть 1", "Am    Dm")
        assertEquals("songs/Группа_/Песня_ часть 1", selected.relative(directory))
        val file = directory.resolve("text.txt")
        assertEquals("Am    Dm\n", file.readText())
        assertTrue(runCatching { selected.importSong("Группа*", "Песня? часть 1", "Другой текст") }.isFailure)
        assertEquals("Am    Dm\n", file.readText())
    }

    @Test fun prepareUsesOnlySelectedLibraryAndPreservesExistingFiles() = runBlocking {
        val other = library(temp.newFolder("other"))
        val target = library(temp.newFolder("selected"))
        other.importSong("Band", "One", "Am")
        other.root.resolve("chords").mkdirs()
        other.root.resolve("chords").resolve("Am.gif").writeText("chord")
        target.importSong("Band", "One", "Dm")
        target.root.resolve("notes.txt").writeText("unrelated")
        target.prepare()
        target.prepare()
        assertEquals("Dm\n", target.songs.descendant("Band/One/text.txt").readText())
        assertFalse(target.root.resolve("chords").exists())
        assertFalse(target.root.resolve("ukuleleChords").exists())
        assertNull(target.managedFile("chords/Am.gif"))
        other.prepare()
        assertEquals("chord", other.root.descendant("chords/Am.gif").readText())
        assertEquals(1, other.files().count())
        assertEquals("unrelated", target.root.resolve("notes.txt").readText())
        assertEquals(1, target.files().count())
        assertNull(target.managedFile("notes.txt"))
        assertNull(target.managedFile("songs/../notes.txt"))
        val artist = other.artists().single()
        assertThrows(IllegalArgumentException::class.java) { target.file(artist) }
        Unit
    }

    @Test fun emptyFolderStaysEmptyWhenAnotherCollectionExists() = runBlocking {
        val other = library(temp.newFolder("other"))
        other.importSong("Band", "One", "Am")
        val target = library(temp.newFolder("selected"))
        target.prepare()
        assertTrue(target.artists().isEmpty())
        assertTrue(target.files().none())
        assertEquals("Am\n", other.songs.descendant("Band/One/text.txt").readText())
    }

    @Test fun failedWriteLeavesCurrentTextIntact() {
        val file = library(temp.root).root.resolve("existing.txt")
        file.writeText("before")
        assertThrows(java.io.IOException::class.java) {
            file.write { it.write(1); throw java.io.IOException("interrupted") }
        }
        assertEquals("before", file.readText())
    }
}
