// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal val libraryWrites = Dispatchers.IO.limitedParallelism(1)

internal val LibraryFile.isSongText: Boolean
    get() = isFile && (name == SettingsContract.GUITAR_TEXT_FILE || name == SettingsContract.UKULELE_TEXT_FILE)

class SongLibrary internal constructor(val root: LibraryFile) {
    companion object {
        fun from(context: Context) = SongLibrary(LibraryLocation.root(context))
    }

    val songs = root.resolve("songs")

    fun file(item: Item): LibraryFile {
        val prefix = songs.path + "/"
        require(item.source.startsWith(prefix))
        return songs.descendant(item.source.removePrefix(prefix))
    }

    fun managedFile(relative: String): LibraryFile? {
        val parts = relative.split('/')
        if (parts.size < 2 || parts.any { it.isBlank() || it == "." || it == ".." }) return null
        if (parts.first() != songs.name) return null
        return root.descendant(relative)
    }

    fun files() = songs.files()
    fun relative(file: LibraryFile) = file.path.removePrefix(root.path + "/")

    internal fun prepare() {
        songs.mkdirs()
        songs.children()
        val probe = songs.resolve("songbook-${java.util.UUID.randomUUID()}.tmp")
        probe.write(replace = false) { }
        probe.delete()
    }

    suspend fun songCount(): Int = withContext(Dispatchers.IO) {
        var count = 0
        for (artist in songs.children()) {
            ensureActive()
            if (!artist.isDirectory) continue
            for (track in artist.children()) {
                ensureActive()
                if (track.isDirectory && track.children().any { it.isSongText }) count++
            }
        }
        count
    }

    suspend fun artists(): List<Item> = withContext(Dispatchers.IO) {
        entries(songs) { artist -> Item(artist.name, artist.path, "folder") }
    }

    suspend fun tracks(artist: Item): List<Item> = withContext(Dispatchers.IO) {
        entries(file(artist), ::track)
    }

    private fun entries(directory: LibraryFile, folder: (LibraryFile) -> Item): List<Item> =
        directory.children().mapNotNull { file ->
            when {
                file.isDirectory -> folder(file)
                file.isFile && file.name.endsWith(".txt") -> Item(file.name, file.path, "text")
                else -> null
            }
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    private fun track(directory: LibraryFile): Item {
        val names = directory.children().filter { it.isFile }.map { it.name }
        return Item(directory.name, directory.path, "folder",
            isMp3 = names.any { it.endsWith(".mp3") },
            isGuitar = SettingsContract.GUITAR_TEXT_FILE in names,
            isUkulele = SettingsContract.UKULELE_TEXT_FILE in names)
    }

    suspend fun importSong(artist: String, title: String, contents: String): LibraryFile =
        withContext(libraryWrites) {
            val artistFolder = phonePath(artist.replace("/", ""))
            val titleFolder = phonePath(title.replace("/", ""))
            val directory = songs.resolve(artistFolder).resolve(titleFolder)
            directory.mkdirs()
            // Sanitized names can collide with an unrelated song already on the phone.
            directory.resolve(SettingsContract.GUITAR_TEXT_FILE).writeText(
                "$contents\n", replace = artistFolder == artist && titleFolder == title
            )
            directory
        }

    suspend fun delete(item: Item): Boolean = withContext(libraryWrites) {
        val directory = file(item)
        directory.delete()
        val parent = requireNotNull(directory.parentFile)
        val empty = parent.children().isEmpty()
        if (empty && parent.path != songs.path) parent.delete()
        empty
    }
}
