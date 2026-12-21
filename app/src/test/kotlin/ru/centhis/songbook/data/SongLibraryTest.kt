// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
        assertTrue(runCatching {
            selected.importSong("Группа*", "Песня? часть 1", "Другой текст", file.readText())
        }.exceptionOrNull() is SongImportNameCollision)
        assertEquals("Am    Dm\n", file.readText())
    }

    @Test fun repeatImportRequiresConfirmationOfTheCurrentText() = runBlocking {
        val library = library(temp.root)
        val directory = library.importSong("Кино", "Звезда", "Am")
        val guitar = directory.resolve("text.txt")
        guitar.writeText("Правки пользователя\n")
        val ukulele = directory.resolve("ukulele.txt").apply { writeText("Укулеле\n") }
        val prefs = directory.resolve("songPrefs.json").apply { writeText("{}") }

        val conflict = runCatching { library.importSong("Кино", "Звезда", "Dm") }
            .exceptionOrNull() as SongImportConflict
        assertEquals("Правки пользователя\n", conflict.existingText)
        assertEquals(conflict.existingText, guitar.readText())

        guitar.writeText("Новые правки\n")
        val newerConflict = runCatching { library.importSong("Кино", "Звезда", "Dm", conflict.existingText) }
            .exceptionOrNull() as SongImportConflict
        assertEquals("Новые правки\n", newerConflict.existingText)
        assertEquals(newerConflict.existingText, guitar.readText())

        library.importSong("Кино", "Звезда", "Dm", newerConflict.existingText)
        assertEquals("Dm\n", guitar.readText())
        assertEquals("Укулеле\n", ukulele.readText())
        assertEquals("{}", prefs.readText())
    }

    @Test fun concurrentFirstImportsCannotReplaceOneAnother() = runBlocking {
        val library = library(temp.root)
        val outcomes = listOf("Am", "Dm").map { contents ->
            async { runCatching { library.importSong("Кино", "Звезда", contents) } }
        }.awaitAll()
        assertEquals(1, outcomes.count { it.isSuccess })
        val conflict = outcomes.mapNotNull { it.exceptionOrNull() }.single() as SongImportConflict
        val guitar = library.songs.descendant("Кино/Звезда/text.txt")
        assertEquals(conflict.existingText, guitar.readText())
    }

    @Test fun openingNewUkuleleDraftDoesNotCreateAFileUntilSaved() = runBlocking {
        val library = library(temp.root)
        val directory = library.importSong("Кино", "Звезда", "Am\nСтрока")
        val item = Item("Звезда", directory.path, "folder")
        val ukulele = directory.resolve("ukulele.txt")
        val draft = library.editDraft(item, ukulele = true)
        assertNull(draft.original)
        assertEquals("Am\nСтрока\n", draft.text)
        assertTrue(draft.hasChanges(draft.text))
        assertFalse(ukulele.exists())
        assertFalse(library.tracks(library.artists().single()).single().isUkulele)

        library.saveEdit(item, true, draft.original, "Dm\nСтрока")
        assertEquals("Dm\nСтрока\n", ukulele.readText())
        assertEquals("Am\nСтрока\n", directory.resolve("text.txt").readText())
        val reopened = library.editDraft(item, true)
        assertFalse(reopened.hasChanges(reopened.text))
    }

    @Test fun savingUkuleleDraftCannotOverwriteAVersionCreatedMeanwhile() = runBlocking {
        val library = library(temp.root)
        val directory = library.importSong("Кино", "Звезда", "Am")
        val item = Item("Звезда", directory.path, "folder")
        val draft = library.editDraft(item, true)
        library.saveEdit(item, true, null, "Dm")
        assertTrue(runCatching { library.saveEdit(item, true, draft.original, "C") }
            .exceptionOrNull() is SongTextChanged)
        assertEquals("Dm\n", directory.resolve("ukulele.txt").readText())
    }

    @Test fun editorPreservesTextChangedSinceItWasOpened() = runBlocking {
        val library = library(temp.root)
        val directory = library.importSong("Кино", "Звезда", "Am")
        val item = Item("Звезда", directory.path, "folder")
        val guitar = directory.resolve("text.txt")
        guitar.writeText("Am\r\nСтрока")
        val draft = library.editDraft(item, false)
        assertEquals("Am\r\nСтрока", draft.original)
        assertFalse(draft.hasChanges("Am\nСтрока\n"))
        assertTrue(draft.hasChanges("Dm\nСтрока\n"))
        guitar.writeText("C\nСтрока\n")
        assertTrue(runCatching { library.saveEdit(item, false, draft.original, "Dm\nСтрока") }
            .exceptionOrNull() is SongTextChanged)
        assertEquals("C\nСтрока\n", guitar.readText())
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
