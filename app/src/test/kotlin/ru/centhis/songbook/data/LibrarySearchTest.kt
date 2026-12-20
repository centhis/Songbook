// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibrarySearchTest {
    @get:Rule val temp = TemporaryFolder()
    private val library by lazy { SongLibrary(TestFile(temp.root)) }

    @Test fun readsBothVersionsOnceAndOnlySearchesLocalSongs() = runBlocking {
        val song = library.importSong("Кино", "Звезда", "Белая ночь")
        song.resolve("ukulele.txt").writeText("Белая ночь\nЯркое солнце")
        song.resolve("songPrefs.json").writeText("Настройки")
        song.resolve("song.mp3").writeText("Звук")
        library.importSong("Другие", "Звезда", "Другая ночь")
        library.songs.descendant("Третий/Луна").apply {
            mkdirs()
            resolve("ukulele.txt").writeText("Песня без гитарного текста")
        }
        val entries = library.searchBatches().toList().flatMap { it.songs }
        fun search(text: String) = LibraryQuery(text).find(entries)
        assertEquals(3, entries.size)
        assertEquals(2, search("звезда").size)
        assertEquals("Кино", search("кино").single().artist.text)
        assertEquals("Луна", search("гитарного").single().title.text)
        assertEquals("Звезда", search("Белая ночь").single().title.text)
        val hit = search("  СОЛНЦЕ  звез\tкино ").single()
        assertEquals(song.path, hit.song.source)
        assertEquals("Яркое солнце", hit.excerpt?.text)
        assertEquals(listOf(6..11), hit.excerpt?.highlights)
        assertTrue(search("настройки").isEmpty())
        assertTrue(search("звук").isEmpty())
        assertTrue(search("кино другая").isEmpty())
        assertTrue(search("  \n ").isEmpty())
    }

    @Test fun preservesOriginalSpellingAndOffsetsAndPrioritisesTitle() {
        fun song(artist: String, title: String, text: String) =
            SearchEntry(artist, Item(title, title, "folder"), listOf(text))
        val entries = listOf(
            song("А", "Вечер", "Вступление\n🎵 Ещё раз, ещё"),
            song("Ещё", "Берег", "День"),
            song("В", "ЕЩЕ", "Ночь"),
        )
        val hits = LibraryQuery("еще").find(entries)
        assertEquals(listOf("ЕЩЕ", "Берег", "Вечер"), hits.map { it.song.name })
        assertNull(hits[0].excerpt)
        assertEquals(listOf(0..2), hits[1].artist.highlights)
        val line = requireNotNull(hits.last().excerpt)
        assertEquals(listOf("Ещё", "ещё"), line.highlights.map { line.text.substring(it) })
        assertEquals(3, LibraryQuery("ЕЩЁ").find(entries).size)
    }

    @Test fun newScanReflectsExternalEditsAndDeletion() = runBlocking {
        val directory = library.importSong("А", "Б", "Первая строка")
        suspend fun matches() = LibraryQuery("первая").find(library.searchBatches().toList().flatMap { it.songs })
        assertEquals(1, matches().size)
        directory.resolve("text.txt").writeText("Изменено")
        assertTrue(matches().isEmpty())
        directory.delete()
        assertTrue(matches().isEmpty())
    }
}
