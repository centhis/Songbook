package ru.centhis.songbook.data

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal val libraryWrites = Dispatchers.IO.limitedParallelism(1)

class SongLibrary(private val files: File) {
    val songs = files.resolve("songs")
    val chords = files.resolve("chords")
    val ukuleleChords = files.resolve("ukuleleChords")

    suspend fun artists(): List<Item> = withContext(Dispatchers.IO) {
        entries(songs) { artist ->
            val tracks = artist.children().filter { it.isDirectory }.map(::track)
            Item(
                artist.name, artist.absolutePath, "folder",
                isMp3 = tracks.all { it.isMp3 },
                isGuitar = tracks.any { it.isGuitar },
                isUkulele = tracks.any { it.isUkulele }
            )
        }
    }

    suspend fun tracks(artist: Item): List<Item> = withContext(Dispatchers.IO) {
        entries(File(artist.source), ::track)
    }

    private fun entries(directory: File, folder: (File) -> Item): List<Item> =
        directory.children().mapNotNull { file ->
            when {
                file.isDirectory -> folder(file)
                file.isFile && file.extension == "txt" -> Item(file.name, file.absolutePath, "text")
                else -> null
            }
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    private fun track(directory: File): Item {
        val files = directory.children().filter { it.isFile }
        return Item(
            directory.name, directory.absolutePath, "folder",
            isMp3 = files.any { it.extension == "mp3" },
            isGuitar = files.any { it.name == SettingsContract.GUITAR_TEXT_FILE },
            isUkulele = files.any { it.name == SettingsContract.UKULELE_TEXT_FILE }
        )
    }

    private fun File.children(): List<File> {
        if (!isDirectory) return emptyList()
        return listFiles()?.toList() ?: throw IOException("Cannot list $this")
    }

    suspend fun importSong(artist: String, title: String, contents: String, cache: File): File =
        withContext(libraryWrites) {
            fun component(name: String) = name.replace("/", "").also {
                require(it.isNotEmpty() && it != "." && it != "..")
            }
            val directory = songs.resolve(component(artist)).resolve(component(title))
            require(directory.canonicalFile.toPath().startsWith(songs.canonicalFile.toPath()))
            Files.createDirectories(directory.toPath())
            Song.write(directory.resolve(SettingsContract.GUITAR_TEXT_FILE), listOf(contents), cache)
            directory
        }

    suspend fun delete(item: Item, prefs: SharedPreferences): Boolean = withContext(libraryWrites) {
        val directory = File(item.source).canonicalFile
        val root = songs.canonicalFile
        require(directory != root && directory.toPath().startsWith(root.toPath()))
        val relative = directory.relativeTo(root).path
        val key = SettingsContract.SONGS_TO_DELETE
        val queue = prefs.getString(key, "").orEmpty()
        prefs.edit().putString(key, if (queue.isEmpty()) relative else "$queue;$relative").apply()
        removeTree(directory)
        val parent = requireNotNull(directory.parentFile)
        val empty = parent.children().isEmpty()
        if (empty) Files.deleteIfExists(parent.toPath())
        empty
    }

    // The existing clear action resets all app files, including songs, but keeps SharedPreferences.
    suspend fun clearCache() = withContext(libraryWrites) {
        removeChildren(files)
    }

    private fun removeChildren(directory: File) {
        var failure: IOException? = null
        for (child in directory.children()) {
            try {
                removeTree(child)
            } catch (error: IOException) {
                failure?.addSuppressed(error) ?: run { failure = error }
            }
        }
        failure?.let { throw it }
    }

    private fun removeTree(file: File) {
        if (!Files.isSymbolicLink(file.toPath())) removeChildren(file)
        Files.deleteIfExists(file.toPath())
    }
}
