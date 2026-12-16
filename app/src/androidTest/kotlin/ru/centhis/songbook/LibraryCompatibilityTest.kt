package ru.centhis.songbook

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences

class LibraryCompatibilityTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val temp = TemporaryFolder(context.cacheDir)

    @Test fun reopeningSongSeesLastSettingAndUnknownFields() = runBlocking {
        val directory = temp.newFolder("songs", "artist", "song")
        val file = File(directory, "songPrefs.json")
        file.writeText("""{"fsSong":"15","other":true}""")
        val item = Item("song", directory.path, "folder")
        val prefs = SongPreferences.load(SongLibrary(temp.root).file(item))
        assertEquals(15, prefs.getInt("fsSong", 0))
        prefs.putInt("fsSong", 16)
        prefs.putInt("fsSong", 17)
        assertEquals(17, SongPreferences.load(SongLibrary(temp.root).file(item)).getInt("fsSong", 0))
        val json = JSONObject(file.readText())
        assertEquals("17", json.get("fsSong"))
        assertEquals(true, json.get("other"))
    }

    @Test fun concurrentDeletesKeepBothQueueEntriesAndRemoveEmptyArtist() = runBlocking {
        val key = "test-${temp.root.name}"
        val prefs = context.getSharedPreferences(key, Context.MODE_PRIVATE)
        try {
            val artist = temp.newFolder("songs", "Artist")
            val tracks = listOf("A", "B").map {
                val path = Files.createDirectory(artist.toPath().resolve(it))
                Item(it, path.toString(), "folder")
            }
            tracks.map { async { SongLibrary(temp.root).delete(it, prefs) } }.awaitAll()
            val queue = prefs.getString(SettingsContract.SONGS_TO_DELETE, "").orEmpty()
            assertEquals(listOf("Artist/A", "Artist/B"), queue.split(';').sorted())
            assertFalse(artist.exists())
        } finally {
            context.deleteSharedPreferences(key)
        }
    }
}
