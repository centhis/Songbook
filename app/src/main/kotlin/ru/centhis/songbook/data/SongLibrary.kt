package ru.centhis.songbook.data

import android.content.Context
import android.content.SharedPreferences
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val libraryWrites = Dispatchers.IO.limitedParallelism(1)

class SongLibrary internal constructor(val root: LibraryFile) {
    constructor(files: File) : this(PrivateFile(files))
    companion object {
        fun from(context: Context) = SongLibrary(LibraryLocation.root(context))
    }

    val songs = root.resolve("songs")
    val chords = root.resolve("chords")
    val ukuleleChords = root.resolve("ukuleleChords")
    private val folders = listOf(songs, chords, ukuleleChords)
    val queueKey = if (root is PrivateFile) SettingsContract.SONGS_TO_DELETE
        else "${SettingsContract.SONGS_TO_DELETE}:${root.path}"

    fun file(item: Item): LibraryFile {
        val prefix = songs.path + "/"
        require(item.source.startsWith(prefix))
        return songs.descendant(item.source.removePrefix(prefix))
    }

    fun managedFile(relative: String): LibraryFile? {
        val parts = relative.split('/')
        if (parts.size < 2 || parts.any { it.isBlank() || it == "." || it == ".." }) return null
        if (folders.none { it.name == parts.first() }) return null
        return root.descendant(relative)
    }

    fun files() = folders.asSequence().flatMap { it.files() }
    fun relative(file: LibraryFile) = file.path.removePrefix(root.path + "/")

    internal fun prepare() {
        for (folder in folders) {
            folder.mkdirs()
            folder.children()
        }
        val probe = songs.resolve("songbook-${java.util.UUID.randomUUID()}.tmp")
        probe.write(replace = false) { }
        probe.delete()
    }

    /** Never overwrite USB edits. Identical copies allow a failed transfer to resume. */
    internal fun copyTo(destination: SongLibrary) {
        val pending = mutableListOf<Pair<LibraryFile, LibraryFile>>()
        for (source in folders) {
            collectCopies(source, destination.root.resolve(source.name), pending)
        }
        for ((source, target) in pending) {
            if (source.isDirectory) target.mkdirs()
            else target.write(replace = false) { out -> source.inputStream().use { it.copyTo(out) } }
        }
    }

    private fun collectCopies(
        source: LibraryFile,
        destination: LibraryFile,
        pending: MutableList<Pair<LibraryFile, LibraryFile>>
    ) {
        if (!source.isDirectory) return
        if (!destination.exists()) pending.add(source to destination)
        else if (!destination.isDirectory) throw LibraryConflict(relative(source))
        val existing = destination.children().associateBy { it.name }
        for (child in source.children()) {
            val target = existing[child.name]
            when {
                child.isDirectory -> collectCopies(child, target ?: destination.resolve(child.name), pending)
                target == null -> pending.add(child to destination.resolve(child.name))
                !target.isFile || child.size != target.size ||
                    child.inputStream().use { a -> target.inputStream().use { b -> !sameContent(a, b) } } ->
                    throw LibraryConflict(relative(child))
            }
        }
    }

    private fun sameContent(source: InputStream, target: InputStream): Boolean {
        val input = DataInputStream(target)
        val left = ByteArray(DEFAULT_BUFFER_SIZE)
        val right = ByteArray(left.size)
        while (true) {
            val count = source.read(left)
            if (count == -1) return input.read() == -1
            input.readFully(right, 0, count)
            if (!left.contentEquals(right)) return false
        }
    }

    suspend fun artists(): List<Item> = withContext(Dispatchers.IO) {
        entries(songs) { artist ->
            val tracks = artist.children().filter { it.isDirectory }.map(::track)
            Item(artist.name, artist.path, "folder",
                isMp3 = tracks.all { it.isMp3 },
                isGuitar = tracks.any { it.isGuitar },
                isUkulele = tracks.any { it.isUkulele })
        }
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
            val directory = songs.resolve(artist.replace("/", "")).resolve(title.replace("/", ""))
            directory.mkdirs()
            directory.resolve(SettingsContract.GUITAR_TEXT_FILE).writeText("$contents\n")
            directory
        }

    suspend fun delete(item: Item, prefs: SharedPreferences): Boolean = withContext(libraryWrites) {
        val directory = file(item)
        val relative = directory.path.removePrefix(songs.path + "/")
        directory.delete()
        val queue = prefs.getString(queueKey, "").orEmpty()
        prefs.edit().putString(queueKey, if (queue.isEmpty()) relative else "$queue;$relative").apply()
        val parent = requireNotNull(directory.parentFile)
        val empty = parent.children().isEmpty()
        if (empty && parent.path != songs.path) parent.delete()
        empty
    }
}

internal class LibraryConflict(val relativePath: String) : IOException(relativePath)
