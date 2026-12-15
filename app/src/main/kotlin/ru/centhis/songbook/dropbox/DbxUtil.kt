package ru.centhis.songbook.dropbox

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import com.dropbox.core.DbxException
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.WriteMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import ru.centhis.songbook.data.SettingsContract
import java.io.File
import java.io.IOException
import java.util.regex.Pattern

internal object DbxUtil {
    private const val TAG = "ru.centhis.songbook.activities.SettingsActivity"
    private val io = Dispatchers.IO.limitedParallelism(1)
    // Keep transfers running if Settings is destroyed. The activity only owns the progress dialog.
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val localFiles = ArrayList<File>()

    fun syncFiles(context: Context, prefs: SharedPreferences): Deferred<Unit> {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        val client = DropboxClientFactory.getClient()
        return syncScope.async {
            deleteQueuedFiles(client, prefs)
            syncListedFiles(appContext, filesDir, client)
        }
    }

    suspend fun getCurrentAccount(client: DbxClientV2) =
        withContext(io) { client.users().getCurrentAccount() }

    private suspend fun deleteQueuedFiles(client: DbxClientV2, prefs: SharedPreferences) {
        val queue = prefs.getString(SettingsContract.SONGS_TO_DELETE, "").orEmpty()
        val songs = decodeDeletionQueue(queue)
        val remaining = songs.toMutableList()
        for (song in songs) {
            try {
                withContext(io) { deleteFile(client, "songs/$song") }
                remaining.remove(song)
                prefs.edit()
                    .putString(SettingsContract.SONGS_TO_DELETE, remaining.joinToString(";"))
                    .apply()
            } catch (error: DbxException) {
                Log.e(TAG, "onError: Failed to delete file", error)
            }
        }
    }

    private fun deleteFile(client: DbxClientV2, path: String) {
        val remotePath = "/$path"
        val metadata = try {
            client.files().getMetadata(remotePath)
        } catch (error: Exception) {
            Log.d("ru.centhis.songbook.activities.MainActivity", "doInBackground: File$remotePath not exist")
            null
        }
        if (metadata != null) {
            client.files().deleteV2(metadata.pathLower)
            val folders = Pattern.compile("/").split(path)
            if (folders.size > 2) {
                val parent = "/${folders[0]}/${folders[1]}"
                if (!client.files().listFolderBuilder(parent).start().hasMore) {
                    client.files().deleteV2(parent)
                }
            }
        }
    }

    private suspend fun syncListedFiles(context: Context, filesDir: File, client: DbxClientV2) {
        val currentLocalFiles = withContext(io) { filesDir.walkTopDown().filter(File::isFile).toList() }
        localFiles.addAll(currentLocalFiles)
        val entries = try {
            withContext(io) { client.files().listFolderBuilder("").withRecursive(true).start().entries }
        } catch (error: DbxException) {
            Log.e(TAG, "Failed to list folder", error)
            Toast.makeText(context, "An error has occured", Toast.LENGTH_SHORT).show()
            return
        }

        val storagePath = filesDir.toString()
        val transfers = mutableListOf<suspend () -> Unit>()
        for (metadata in entries.filterIsInstance<FileMetadata>()) {
            try {
                val file = File(storagePath + metadata.pathDisplay)
                val transfer = chooseTransfer(
                    localExists = file.exists(),
                    localSize = file.length(),
                    localModified = file.lastModified(),
                    remoteSize = metadata.size,
                    remoteModified = metadata.serverModified.time,
                )
                when (transfer) {
                    Transfer.DOWNLOAD -> transfers.add { downloadFile(context, filesDir, client, metadata) }
                    Transfer.UPLOAD -> transfers.add { uploadFile(context, client, file, metadata.pathLower) }
                    null -> Unit
                }
            } catch (error: Exception) {
                error.printStackTrace()
            }
        }
        for (localFile in localFiles) {
            val remotePath = localFile.absolutePath.substring(storagePath.length)
            if (entries.none { it.pathDisplay == remotePath }) {
                transfers.add { uploadFile(context, client, localFile, remotePath) }
            }
        }
        for (transfer in transfers) {
            transfer()
        }
    }

    private suspend fun downloadFile(
        context: Context,
        filesDir: File,
        client: DbxClientV2,
        metadata: FileMetadata,
    ) {
        val directoryError = try {
            withContext(io) {
                val directory = checkNotNull(File(filesDir.toString() + metadata.pathDisplay).parentFile)
                val file = File(directory, metadata.name)
                val error = if (!directory.exists()) {
                    if (directory.mkdirs()) null else RuntimeException("Unable to create directory: $directory")
                } else if (!directory.isDirectory) {
                    return@withContext IllegalStateException("Download path is not a directory: $directory")
                } else {
                    null
                }
                if (file.exists()) file.delete()
                file.outputStream().use { output ->
                    client.files().downloadBuilder(metadata.pathLower).start().download(output)
                }
                error
            }
        } catch (error: DbxException) {
            error
        } catch (error: IOException) {
            error
        }
        if (directoryError != null) showTransferError(context, "download", directoryError)
    }

    private suspend fun uploadFile(context: Context, client: DbxClientV2, file: File, remotePath: String?) {
        try {
            val result = withContext(io) {
                file.inputStream().use { input ->
                    client.files().uploadBuilder(remotePath).withMode(WriteMode.OVERWRITE).uploadAndFinish(input)
                }
            }
            if (result == null) showTransferError(context, "upload", null)
        } catch (error: DbxException) {
            showTransferError(context, "upload", error)
        } catch (error: IOException) {
            showTransferError(context, "upload", error)
        }
    }

    private fun showTransferError(context: Context, operation: String, error: Exception?) {
        Log.e(TAG, "Failed to $operation file", error)
        Toast.makeText(context, "An error has occured", Toast.LENGTH_LONG).show()
    }
}
