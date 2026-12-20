// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

import android.content.Context
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import ru.centhis.songbook.data.LibraryFile
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.libraryWrites
import ru.centhis.songbook.data.phonePath

private val running = Mutex()

internal suspend fun syncLibrary(
    context: Context,
    createStore: () -> CloudStore,
    progress: (SyncProgress) -> Unit,
    resolve: suspend (Conflict) -> Choice,
): SyncReport = withContext(libraryWrites) {
    if (!running.tryLock()) throw IOException("Synchronization already running")
    try {
        if (!LibraryLocation.available(context)) throw IOException("Library unavailable")
        val library = SongLibrary.from(context)
        val store = createStore()
        val files = HistoryFiles(context.noBackupFilesDir, library.root.path, store.accountKey)
        val history = files.load()
        try {
            LibrarySync(library, store, history, progress).run { conflict ->
                val decision = resolve(conflict)
                if (LibraryLocation.selected(context)?.toString() != library.root.path ||
                    !LibraryLocation.available(context)) throw IOException("Library changed")
                decision
            }
        } finally {
            // Keep completed operations even if a later transfer failed or was cancelled.
            files.save(history)
        }
    } finally {
        running.unlock()
    }
}

internal class LibrarySync(
    private val library: SongLibrary,
    private val store: CloudStore,
    private val history: SyncHistory,
    private val progress: (SyncProgress) -> Unit = {},
) {
    private data class Local(val file: LibraryFile, val hash: String, val modified: Long)

    suspend fun run(resolve: suspend (Conflict) -> Choice): SyncReport {
        progress(SyncProgress(SyncStage.LOCAL_LIST))
        val local = library.files().asIterable().index { library.relative(it) }
        progress(SyncProgress(SyncStage.CLOUD_LIST))
        val cloud = CloudPaths(store.list().index(allowBackslash = true) { it.path }.values, local.keys, history)
        val remote = cloud.byPhoneName
        val localDirs = directories(local.values.map(library::relative))
        val remoteDirs = directories(remote.keys)
        val paths = local.keys + remote.keys
        if (paths.any { it !in cloud.blocked && (it in localDirs || it in remoteDirs) }) throw IOException("File and directory name conflict")
        val active = paths.mapTo(hashSetOf(), ::key)
        history.common.keys.retainAll(active)
        history.downloads.keys.retainAll(active)
        var uploaded = 0
        var downloaded = 0
        var deleted = 0
        var skipped = 0

        TransferQueue(progress).use { transfers ->
            for ((index, name) in paths.withIndex()) {
                currentCoroutineContext().ensureActive()
                transfers.collectReady()
                val completed = index - transfers.size
                if (name in cloud.blocked) {
                    progress(SyncProgress(SyncStage.CHECK, completed, paths.size, cloud.blocked.getValue(name).first()))
                    continue
                }
                val id = key(name)
                val there = remote[name]
                val path = local[name]?.let(library::relative) ?: requireNotNull(there).path
                fun status(stage: SyncStage) = SyncProgress(stage, index - transfers.size, paths.size, path)
                progress(status(SyncStage.CHECK))
                val here = local[name]?.let { inspect(it, id) }
                val previous = history.common[id]
                if (here != null && here.hash == there?.hash) {
                    history.common[id] = here.hash
                    continue
                }

                val choice = when {
                    here == null && previous == null -> Choice.REMOTE
                    there == null && previous == null -> Choice.LOCAL
                    here == null && there?.hash == previous -> Choice.LOCAL
                    there == null && here?.hash == previous -> Choice.REMOTE
                    here != null && there != null && here.modified > 0 && there.modified > 0 &&
                        here.modified != there.modified ->
                        if (here.modified > there.modified) Choice.LOCAL else Choice.REMOTE
                    else -> {
                        transfers.drain()
                        resolve(Conflict(path, here?.modified, there?.modified))
                    }
                }
                currentCoroutineContext().ensureActive()
                if (choice == Choice.SKIP) {
                    skipped++
                    continue
                }
                // Resolve afresh: entries returned by a tree listing have cached metadata.
                val localPath = if (here == null) localDirs.align(phonePath(path)) else path
                val target = library.managedFile(localPath) ?: throw IOException("Invalid path")
                when {
                    choice == Choice.LOCAL && here != null -> {
                        transfers.submit(status(SyncStage.UPLOAD), {
                            val result = uploadSource(target, here).use {
                                store.upload(there?.path ?: cloud.uploadPath(path), there, here.modified, here.file.size, it)
                            }
                            if (result.hash != here.hash) throw IOException("Upload checksum mismatch")
                        }) {
                            history.common[id] = here.hash
                            uploaded++
                        }
                    }
                    choice == Choice.REMOTE && there != null -> {
                        // Siblings can share a new directory. Create it once on the writer.
                        target.parentFile?.mkdirs()
                        transfers.submit(status(SyncStage.DOWNLOAD), {
                            download(target, here, there)
                        }) { stamp ->
                            history.downloads[id] = stamp
                            history.common[id] = there.hash
                            downloaded++
                        }
                    }
                    else -> {
                        transfers.drain()
                        progress(status(SyncStage.DELETE))
                        verifyLocal(target, here)
                        if (here != null) deleteLocal(target) else store.delete(requireNotNull(there))
                        history.common.remove(id)
                        history.downloads.remove(id)
                        deleted++
                    }
                }
            }
        }
        progress(SyncProgress(SyncStage.SAVING, paths.size, paths.size))
        val blocked = cloud.blocked.values.flatten()
        return SyncReport(uploaded, downloaded, deleted, skipped + blocked.size, blocked)
    }

    private fun inspect(file: LibraryFile, id: String): Local {
        val modified = file.modified
        val stamp = history.downloads[id]?.takeIf { it.written == modified }
        // When Dropbox needs its block digest and a download stamp needs MD5,
        // feed both digests from one read of the document provider.
        val md5 = if (stamp != null && store.hashKind != HashKind.MD5) ContentHash(HashKind.MD5) else null
        val digest = ContentHash(store.hashKind, md5)
        file.inputStream().use { it.copyTo(digest, 64 * 1024) }
        val hash = digest.finish()
        if (stamp != null && stamp.md5 == (md5?.finish() ?: hash)) return Local(file, hash, stamp.edited)
        history.downloads.remove(id)
        return Local(file, hash, modified)
    }

    private fun uploadSource(target: LibraryFile, expected: Local): InputStream {
        val size = expected.file.size
        if (size !in 0L..SNAPSHOT_LIMIT) {
            verifyLocal(target, expected)
            return target.inputStream()
        }
        // Upload the exact small snapshot just verified, without reopening its URI.
        val bytes = ByteArray(size.toInt())
        DataInputStream(target.inputStream()).use {
            it.readFully(bytes)
            if (it.read() != -1) throw IOException("Local file grew during sync")
        }
        if (bytes.inputStream().fingerprint(store.hashKind) != expected.hash) {
            throw IOException("Local file changed during sync")
        }
        return bytes.inputStream()
    }

    private fun verifyLocal(target: LibraryFile, expected: Local?) {
        val unchanged = if (expected == null) !target.exists() else
            target.isFile && target.inputStream().fingerprint(store.hashKind) == expected.hash
        if (!unchanged) throw IOException("Local file changed during sync")
    }

    private fun download(target: LibraryFile, here: Local?, remote: RemoteFile): DownloadStamp {
        verifyLocal(target, here)
        try {
            return downloadOnce(target, here, remote)
        } catch (error: IOException) {
            if (error !is SocketTimeoutException && error !is SocketException) throw error
            // The provider discarded the partial staging file. Recheck before starting over.
            verifyLocal(target, here)
            return downloadOnce(target, here, remote)
        }
    }

    private fun downloadOnce(target: LibraryFile, here: Local?, remote: RemoteFile): DownloadStamp {
        var checksum = ""
        target.write(replace = here != null) { output ->
            val md5 = ContentHash(HashKind.MD5, output)
            val check = if (store.hashKind == HashKind.MD5) md5 else ContentHash(store.hashKind, md5)
            store.download(remote, check)
            val hash = check.finish()
            if (check.size != remote.size || hash != remote.hash) throw IOException("Download checksum mismatch")
            checksum = if (md5 === check) hash else md5.finish()
            verifyLocal(target, here)
        }
        return DownloadStamp(target.modified, remote.modified, checksum)
    }

    private fun deleteLocal(target: LibraryFile) {
        target.delete()
        var parent = target.parentFile
        while (parent != null && parent.parentFile?.path != library.root.path) {
            if (parent.parentFile == null || parent.children().isNotEmpty()) break
            parent.delete()
            parent = parent.parentFile
        }
    }

    // Android and Dropbox can match names ignoring case. Drive can create a second
    // folder instead, so use the spelling already present on the destination.
    private fun directories(paths: Collection<String>): Map<String, String> = buildMap {
        for (path in paths) {
            var parent = path.substringBeforeLast('/')
            while (parent.isNotEmpty()) {
                val previous = put(parent.lowercase(), parent)
                if (previous != null) {
                    if (previous != parent) throw IOException("Ambiguous folder names")
                    break
                }
                parent = parent.substringBeforeLast('/', "")
            }
        }
    }

    private fun Map<String, String>.align(path: String): String {
        var parent = path.substringBeforeLast('/')
        while (parent.isNotEmpty()) {
            get(parent.lowercase())?.let { return it + path.substring(parent.length) }
            parent = parent.substringBeforeLast('/', "")
        }
        return path
    }

    private fun <T> Iterable<T>.index(allowBackslash: Boolean = false, pathOf: (T) -> String): Map<String, T> {
        val result = linkedMapOf<String, T>()
        for (file in this) {
            val path = pathOf(file)
            if (temporary.matches(path.substringAfterLast('/'))) continue
            if (library.managedFile(path) == null || (!allowBackslash && '\\' in path) ||
                result.put(path.lowercase(), file) != null) throw IOException("Invalid or duplicate path")
        }
        return result
    }

    private companion object {
        const val SNAPSHOT_LIMIT = 256L * 1024
        val temporary = Regex("""songbook-[0-9a-f-]{36}\.(tmp|bak)""")
    }
}
