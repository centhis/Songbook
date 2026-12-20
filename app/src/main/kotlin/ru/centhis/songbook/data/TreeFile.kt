// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Documents
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** Use provider-issued document IDs. Never convert a tree URI to a filesystem path. */
internal class TreeFile private constructor(
    private val resolver: ContentResolver,
    private val tree: Uri,
    override val parentFile: TreeFile?,
    name: String,
    private val listed: Entry?
) : LibraryFile(if (parentFile == null) tree.toString() else "${parentFile.path}/$name", name) {
    constructor(resolver: ContentResolver, tree: Uri) : this(resolver, tree, null, "", null)

    private data class Entry(val id: String, val name: String, val directory: Boolean, val size: Long, val modified: Long)
    private val entry: Entry? get() = listed ?: if (parentFile == null) {
        Entry(Documents.getTreeDocumentId(tree), "", true, 0, 0)
    } else parentFile.list().firstOrNull { it.name == name }

    override val uri: Uri? get() = entry?.let { Documents.buildDocumentUriUsingTree(tree, it.id) }
    override val isDirectory get() = entry?.directory == true
    override val isFile get() = entry?.directory == false
    override val size get() = entry?.size ?: 0L
    override val modified get() = entry?.modified ?: 0L
    override fun child(name: String) = TreeFile(resolver, tree, this, name, null)

    fun canAccessRoot(): Boolean = access {
        val root = Documents.buildDocumentUriUsingTree(tree, Documents.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)
        resolver.query(root, columns, null, null, null)?.use {
            it.moveToFirst() && it.getString(0) == Document.MIME_TYPE_DIR &&
                it.getInt(1) and Document.FLAG_DIR_SUPPORTS_CREATE != 0
        } == true
    }

    private fun list(): List<Entry> = access {
        val directory = entry ?: return@access emptyList()
        if (!directory.directory) throw IOException("Expected a directory")
        if (parentFile == null && !canAccessRoot()) throw IOException("Library folder unavailable")
        val children = Documents.buildChildDocumentsUriUsingTree(tree, directory.id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("Cannot list folder")
        cursor.use {
            // An incomplete directory cannot be used as evidence that files were deleted.
            if (it.extras.getBoolean(Documents.EXTRA_LOADING) || it.extras.containsKey(Documents.EXTRA_ERROR)) {
                throw IOException("Incomplete directory listing")
            }
            buildList {
                while (it.moveToNext()) {
                    add(Entry(it.getString(0), it.getString(1), it.getString(2) == Document.MIME_TYPE_DIR,
                        it.getLong(3), it.getLong(4)))
                }
            }
        }
    }

    override fun children(): List<LibraryFile> = list().map { TreeFile(resolver, tree, this, it.name, it) }

    private fun create(filename: String, mime: String): Uri {
        val parent = uri ?: throw IOException("Missing parent")
        val created = Documents.createDocument(resolver, parent, mime, filename)
            ?: throw IOException("Cannot create $filename")
        if (list().none { it.name == filename && it.id == Documents.getDocumentId(created) }) {
            Documents.deleteDocument(resolver, created)
            throw IOException("Provider changed the requested name")
        }
        return created
    }

    override fun mkdirs(): Unit = access {
        if (isDirectory) return@access
        val parent = parentFile ?: throw IOException("Missing root")
        parent.mkdirs()
        parent.create(name, Document.MIME_TYPE_DIR)
    }

    override fun inputStream() = access {
        resolver.openInputStream(uri ?: throw IOException("Missing $name")) ?: throw IOException("Cannot read $name")
    }

    override fun delete(): Unit = access {
        if (parentFile == null) throw IOException("Cannot delete library root")
        val target = uri ?: return@access
        if (!Documents.deleteDocument(resolver, target)) throw IOException("Cannot delete $name")
    }

    override fun write(replace: Boolean, copy: (OutputStream) -> Unit): Unit = access {
        val parent = parentFile ?: throw IOException("Cannot write root")
        val previous = entry
        if (previous != null && (!replace || previous.directory)) throw IOException("Name already in use")
        val token = UUID.randomUUID()
        val staging = parent.create("songbook-$token.tmp", "application/octet-stream")
        var committed = false
        try {
            val output = resolver.openOutputStream(staging, "wt") ?: throw IOException("Cannot write $name")
            output.use(copy)
            val original = previous?.let { Documents.buildDocumentUriUsingTree(tree, it.id) }
            val backup = original?.let { rename(it, "songbook-$token.bak") }
            try {
                val saved = rename(staging, name)
                if (parent.list().none { it.name == name && it.id == Documents.getDocumentId(saved) }) {
                    Documents.deleteDocument(resolver, saved)
                    throw IOException("Cannot save as $name")
                }
                committed = true
            } finally {
                if (backup != null) {
                    if (committed) Documents.deleteDocument(resolver, backup) else rename(backup, name)
                }
            }
        } finally {
            if (!committed) runCatching { Documents.deleteDocument(resolver, staging) }
                .onFailure { Log.w("Library", "Could not remove staging document", it) }
        }
    }

    private fun rename(document: Uri, filename: String): Uri =
        Documents.renameDocument(resolver, document, filename) ?: throw IOException("Cannot rename $filename")

    private inline fun <T> access(block: () -> T): T = try {
        block()
    } catch (e: RuntimeException) {
        throw IOException("Cannot access selected folder", e)
    }
}
