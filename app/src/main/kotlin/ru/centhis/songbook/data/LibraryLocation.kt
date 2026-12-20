// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object LibraryLocation {
    private const val KEY = "libraryTree"
    private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private fun preferences(context: Context) =
        context.getSharedPreferences(SettingsContract.APP_NAME, Context.MODE_PRIVATE)

    fun selected(context: Context): Uri? = preferences(context).getString(KEY, null)?.let(Uri::parse)

    fun label(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree)
        .replaceFirst("primary:", "Внутренняя память / ").replace(":", " / ")

    fun root(context: Context): LibraryFile = selected(context)?.let { TreeFile(context.contentResolver, it) }
        ?: throw IOException("Library folder has not been selected")

    suspend fun available(context: Context): Boolean = withContext(Dispatchers.IO) {
        val tree = selected(context) ?: return@withContext false
        val resolver = context.contentResolver
        try {
            resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission } &&
                TreeFile(resolver, tree).canAccessRoot()
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun release(context: Context, tree: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(tree, FLAGS)
        } catch (error: SecurityException) {
            Log.w("Library", "Folder access was already revoked", error)
        }
    }

    suspend fun select(context: Context, tree: Uri) = withContext(libraryWrites) {
        if (tree.authority != "com.android.externalstorage.documents" ||
            DocumentsContract.getTreeDocumentId(tree).substringAfter(':').isBlank()) {
            throw IOException("Choose a local folder")
        }
        val resolver = context.contentResolver
        val previous = selected(context)
        resolver.takePersistableUriPermission(tree, FLAGS)
        try {
            val target = TreeFile(resolver, tree)
            val destination = SongLibrary(target)
            destination.prepare()
            val prefs = preferences(context)
            val edit = prefs.edit().putString(KEY, tree.toString())
                .remove(SettingsContract.CURRENT_AUTHOR).remove(SettingsContract.CURRENT_SOURCE)
            if (!edit.commit()) throw IOException("Cannot persist selection")
        } catch (error: Exception) {
            if (previous != tree) release(context, tree)
            throw error
        }
        if (previous != null && previous != tree) {
            release(context, previous)
        }
    }
}
