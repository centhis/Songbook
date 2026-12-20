// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.After
import org.junit.Before
import org.junit.Assume.assumeNotNull
import org.junit.Test
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences

class LibraryCompatibilityTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "Compatibility-${UUID.randomUUID()}"
    private val library by lazy { SongLibrary.from(context) }
    private val artist by lazy { library.songs.resolve(name) }

    @Before fun requireTree() = assumeNotNull(LibraryLocation.selected(context))

    @After fun cleanup() {
        if (LibraryLocation.selected(context) != null && artist.isDirectory) artist.delete()
    }

    @Test fun reopeningSongSeesLastSettingAndUnknownFields() = runBlocking {
        val directory = artist.resolve("song").apply { mkdirs() }
        val file = directory.resolve("songPrefs.json")
        file.writeText("""{"fsSong":"15","other":true}""")
        val item = Item("song", directory.path, "folder")
        val prefs = SongPreferences.load(library.file(item))
        assertEquals(15, prefs.getInt("fsSong", 0))
        prefs.putInt("fsSong", 16)
        prefs.putInt("fsSong", 17)
        prefs.putString("fingering.GUITAR.9:0,3,7:-:-", "-1,0,2,2,1,0")
        prefs.putString("fingering.UKULELE.9:0,3,7:-:-", "2,0,0,0")
        val reopened = SongPreferences.load(library.file(item))
        assertEquals(17, reopened.getInt("fsSong", 0))
        assertEquals("-1,0,2,2,1,0", reopened.getString("fingering.GUITAR.9:0,3,7:-:-"))
        assertEquals("2,0,0,0", reopened.getString("fingering.UKULELE.9:0,3,7:-:-"))
        val json = JSONObject(file.readText())
        assertEquals("17", json.get("fsSong"))
        assertEquals(true, json.get("other"))
    }

    @Test fun concurrentDeletesRemoveEmptyArtist() = runBlocking {
        val tracks = listOf("A", "B").map {
            val path = artist.resolve(it).apply { mkdirs() }
            Item(it, path.path, "folder")
        }
        tracks.map { async { library.delete(it) } }.awaitAll()
        assertFalse(artist.exists())
    }
}
