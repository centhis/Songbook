// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.CommitInfo
import com.dropbox.core.v2.files.CreateFolderErrorException
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.FolderMetadata
import com.dropbox.core.v2.files.GetMetadataErrorException
import com.dropbox.core.v2.files.Metadata
import com.dropbox.core.v2.files.UploadSessionCursor
import com.dropbox.core.v2.files.WriteConflictError
import com.dropbox.core.v2.files.WriteMode
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Date
import ru.centhis.songbook.sync.CloudStore
import ru.centhis.songbook.sync.HashKind
import ru.centhis.songbook.sync.RemoteFile
import ru.centhis.songbook.sync.libraryFolders

internal class DropboxStore(client: DbxClientV2) : CloudStore {
    private val files = client.files()
    private val knownFolders = mutableSetOf<String>()
    private val account by lazy { client.users().currentAccount }
    override val accountKey: String get() = "dropbox:${account.accountId}"
    val accountLabel: String get() = account.email
    override val hashKind = HashKind.DROPBOX

    override fun list(): List<RemoteFile> = synchronized(knownFolders) {
        knownFolders.clear()
        val listedFolders = mutableSetOf<String>()
        libraryFolders.flatMap { root -> listRoot(root, listedFolders) }.also {
            knownFolders.addAll(listedFolders)
        }
    }

    private fun listRoot(root: String, listedFolders: MutableSet<String>): List<RemoteFile> {
        val folder = findFolder("/$root") ?: return emptyList()
        val entries = mutableMapOf<String, Metadata>()
        var page = files.listFolderBuilder("/$root").withRecursive(true).start()
        while (true) {
            for (entry in page.entries) {
                entries[mountedPath(entry)] = entry
            }
            if (!page.hasMore) break
            page = files.listFolderContinue(page.cursor)
        }

        val rootKey = mountedPath(folder)
        val rootPrefix = "$rootKey/"
        // Only the final component of pathDisplay is guaranteed to have the correct case.
        val folderPaths = mutableMapOf(rootKey to "/$root")
        val folders = entries.entries.asSequence().filter { it.value is FolderMetadata }
        for ((key, entry) in folders.sortedBy { it.key.length }) {
            if (!key.startsWith(rootPrefix)) continue
            val parentPath = folderPaths[key.substringBeforeLast('/')] ?: continue
            folderPaths[key] = "$parentPath/${entry.name}"
        }
        listedFolders.addAll(folderPaths.values)

        return entries.values.filterIsInstance<FileMetadata>().map { file ->
            val fileKey = mountedPath(file)
            if (!fileKey.startsWith(rootPrefix)) throw IOException("File outside Dropbox library: $fileKey")
            val parentKey = fileKey.substringBeforeLast('/')
            val parentPath = folderPaths[parentKey]
                ?: throw IOException("Missing Dropbox folder in listing: $parentKey")
            file.toRemoteFile("${parentPath.removePrefix("/")}/${file.name}")
        }
    }

    override fun download(file: RemoteFile, output: OutputStream) {
        checkedPath(file.path)
        files.download("/${file.path}").use { download ->
            val current = download.result
            if (current.id != file.id || current.rev != file.revision) {
                throw IOException("Dropbox file changed: ${file.path}")
            }
            download.download(output)
        }
    }

    override fun upload(path: String, previous: RemoteFile?, modified: Long, size: Long, input: InputStream): RemoteFile {
        val components = checkedPath(path)
        require(size >= 0)
        require(previous == null || previous.path == path)
        if (previous == null) ensureParents(components.dropLast(1))

        val mode = previous?.let { WriteMode.update(it.revision) } ?: WriteMode.ADD
        val clientModified = modified.takeIf { it > 0 }?.let(::Date)
        val source = DataInputStream(input)
        val metadata = if (size > CHUNK_SIZE) {
            val commit = CommitInfo.newBuilder("/$path")
                .withMode(mode).withStrictConflict(true).withClientModified(clientModified).build()
            uploadLargeFile(commit, size, source)
        } else {
            val content = ByteArray(size.toInt())
            source.readFully(content)
            if (source.read() != -1) throw IOException("File size changed: $path")
            files.uploadBuilder("/$path").withMode(mode)
                .withStrictConflict(true).withClientModified(clientModified).uploadAndFinish(content.inputStream())
        }
        if (metadata.size != size) throw IOException("Unexpected Dropbox upload size: $path")
        return metadata.toRemoteFile(path)
    }

    override fun delete(file: RemoteFile) {
        checkedPath(file.path)
        // A revision precondition limits this endpoint to the planned file, even if a folder replaces it.
        files.deleteV2("/${file.path}", file.revision)
    }

    private fun ensureParents(components: List<String>) {
        synchronized(knownFolders) {
            var path = ""
            for (component in components) {
                path += "/$component"
                if (path in knownFolders) continue
                try {
                    files.createFolderV2(path, false)
                } catch (error: CreateFolderErrorException) {
                    val detail = error.errorValue
                    if (!detail.isPath || !detail.pathValue.isConflict ||
                        detail.pathValue.conflictValue != WriteConflictError.FOLDER || findFolder(path) == null
                    ) throw error
                }
                knownFolders.add(path)
            }
        }
    }

    private fun findFolder(path: String): FolderMetadata? {
        val metadata = try {
            files.getMetadata(path)
        } catch (error: GetMetadataErrorException) {
            val detail = error.errorValue
            if (detail.isPath && detail.pathValue.isNotFound) return null
            throw error
        }
        if (metadata !is FolderMetadata || metadata.name != path.substringAfterLast('/')) {
            throw IOException("Unexpected Dropbox folder at $path")
        }
        return metadata
    }

    private fun uploadLargeFile(commit: CommitInfo, size: Long, input: DataInputStream): FileMetadata {
        val chunk = ByteArray(CHUNK_SIZE)
        input.readFully(chunk)
        val session = files.uploadSessionStart().uploadAndFinish(chunk.inputStream())
        var offset = chunk.size.toLong()
        while (size - offset > chunk.size) {
            input.readFully(chunk)
            val cursor = UploadSessionCursor(session.sessionId, offset)
            files.uploadSessionAppendV2(cursor).uploadAndFinish(chunk.inputStream())
            offset += chunk.size
        }
        val remaining = (size - offset).toInt()
        input.readFully(chunk, 0, remaining)
        if (input.read() != -1) throw IOException("File size changed: ${commit.path}")
        val cursor = UploadSessionCursor(session.sessionId, offset)
        return files.uploadSessionFinish(cursor, commit)
            .uploadAndFinish(ByteArrayInputStream(chunk, 0, remaining))
    }

    private fun FileMetadata.toRemoteFile(path: String): RemoteFile {
        checkedPath(path)
        val hash = contentHash ?: throw IOException("Missing Dropbox content hash: $path")
        return RemoteFile(path, id, rev, clientModified.time, size, hash)
    }

    private fun mountedPath(entry: Metadata): String =
        entry.pathLower ?: throw IOException("Missing Dropbox path: ${entry.name}")

    private fun checkedPath(path: String): List<String> {
        val components = path.split('/')
        require(components.size >= 2 && components.first() in libraryFolders &&
            components.none { it.isBlank() || it == "." || it == ".." || '\u0000' in it }) {
            "Invalid Dropbox library path: $path"
        }
        return components
    }

    private companion object {
        const val CHUNK_SIZE = 8 * 1024 * 1024
    }
}
