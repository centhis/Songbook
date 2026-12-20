// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

// ExternalStorageProvider substitutes underscores in FAT-incompatible names.
// Keep the original metadata for every operation against the provider.
private val invalidCharacters = Regex("""[\x00-\x1f\x7f"*:<>?\\|]""")
internal fun phonePath(path: String) = invalidCharacters.replace(path, "_")

internal class CloudPaths(
    files: Collection<RemoteFile>,
    local: Set<String>,
    history: SyncHistory,
) {
    val byPhoneName = mutableMapOf<String, RemoteFile>()
    val blocked = mutableMapOf<String, MutableList<String>>()
    private val originalDirs = mutableMapOf<String, String>()

    init {
        val owners = mutableMapOf<String, String>()
        val ambiguous = mutableSetOf<String>()
        val localDirs = local.flatMapTo(hashSetOf()) { it.parents() }
        val pairedDirs = mutableSetOf<String>()
        for (file in files) {
            val name = phonePath(file.path).lowercase()
            byPhoneName[name] = file
            if (key(name) in history.common) pairedDirs.addAll(name.parents())
            for (source in file.path.parents() + file.path) {
                val target = phonePath(source).lowercase()
                val other = owners.put(target, source)
                if (other != null && other != source) ambiguous.add(target)
                if (source != file.path) originalDirs[target] = source
                if (target.substringAfterLast('/').encodeToByteArray().size > 255) ambiguous.add(target)
            }
        }
        // An existing underscore folder may belong to an unrelated local artist.
        for ((name, source) in originalDirs) {
            if (name in localDirs && source != phonePath(source) && name !in pairedDirs) ambiguous.add(name)
        }
        for (file in files) {
            val path = phonePath(file.path)
            val name = path.lowercase()
            if (path != file.path && name in local && key(name) !in history.common) ambiguous.add(name)
            if (name in ambiguous || name.parents().any { it in ambiguous }) {
                blocked.getOrPut(name) { mutableListOf() }.add(file.path)
            }
        }
        for (name in local) {
            if (name !in blocked && (name in ambiguous || name.parents().any { it in ambiguous })) {
                blocked[name] = mutableListOf(name)
            }
        }
    }

    fun uploadPath(path: String): String {
        for (parent in path.parents()) {
            originalDirs[parent.lowercase()]?.let { return it + path.substring(parent.length) }
        }
        return path
    }

    private fun String.parents() = generateSequence(substringBeforeLast('/', "")) {
        it.substringBeforeLast('/', "")
    }.takeWhile { it.isNotEmpty() }.toList()
}
