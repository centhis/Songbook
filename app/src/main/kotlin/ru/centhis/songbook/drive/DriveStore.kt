package ru.centhis.songbook.drive

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import ru.centhis.songbook.sync.CloudStore
import ru.centhis.songbook.sync.HashKind
import ru.centhis.songbook.sync.RemoteFile
import ru.centhis.songbook.sync.libraryFolders

internal class DriveStore(
    private val accessToken: String,
    private val client: OkHttpClient = driveClient,
) : CloudStore {
    override val hashKind = HashKind.MD5

    private val myDriveId by lazy {
        json(fileRequest("root")).getString("id")
    }
    // A replacement Songbook folder needs its own deletion history.
    private val songbookId by lazy {
        folder(myDriveId, SONGBOOK, create = true)!!.id
    }
    override val accountKey: String by lazy {
        val about = apiUrl.newBuilder().addPathSegment("about")
            .addQueryParameter("fields", "user(permissionId)").build()
        val id = json(request().url(about).build()).getJSONObject("user").getString("permissionId")
        check(id.isNotBlank()) { "Google Drive account could not be identified" }
        "drive:$id:$songbookId"
    }

    override fun list(): List<RemoteFile> {
        val root = currentRoot()
        val pending = ArrayDeque<Pair<String, String>>()
        val visited = mutableSetOf(root)
        for (name in libraryFolders) {
            val entry = folder(root, name, create = false) ?: continue
            check(visited.add(entry.id)) { "Google Drive entry appears more than once at $name" }
            pending.addLast(name to entry.id)
        }
        val result = mutableListOf<RemoteFile>()
        while (pending.isNotEmpty()) {
            val (path, id) = pending.removeFirst()
            val names = mutableSetOf<String>()
            for (child in children(id)) {
                check(validName(child.name)) { "Invalid Google Drive name in $path" }
                check(names.add(child.name)) { "Duplicate Google Drive entry at $path/${child.name}" }
                val childPath = "$path/${child.name}"
                check(visited.add(child.id)) { "Google Drive entry appears more than once at $childPath" }
                if (child.isFolder) pending.addLast(childPath to child.id)
                else result.add(child.remoteFile(childPath))
            }
        }
        return result
    }

    override fun download(file: RemoteFile, output: OutputStream) {
        val target = target(file.path, createParents = false)
        checkedFile(target, file)
        val digest = MessageDigest.getInstance("MD5")
        val media = filesUrl.newBuilder().addPathSegment(file.id).addQueryParameter("alt", "media").build()
        val count = execute(request().url(media).build()).use { response ->
            response.body.byteStream().copyTo(DigestOutputStream(output, digest))
        }
        check(count == file.size && digest.digest().toByteString().hex() == file.hash) {
            "Google Drive file changed during download at ${file.path}"
        }
    }

    override fun upload(
        path: String,
        previous: RemoteFile?,
        modified: Long,
        size: Long,
        input: InputStream,
    ): RemoteFile {
        require(size >= 0)
        require(previous == null || previous.path == path)
        val target = target(path, createParents = previous == null)
        val current = if (previous != null) {
            checkedFile(target, previous)
        } else {
            check(uniqueChild(target.parent, target.name) == null) { "Google Drive entry appeared at $path" }
            null
        }
        val metadata = JSONObject()
        if (current == null) {
            metadata.put("name", target.name).put("parents", JSONArray().put(target.parent))
        }
        if (modified > 0) metadata.put("modifiedTime", Instant.ofEpochMilli(modified).toString())

        val data = StreamBody(input, size)
        val updated = upload(metadata, data, current, target, previous)
        updated.checkLocation(target.parent, target.name)
        check(current == null || updated.id == current.entry.id) { "Google Drive file identity changed at $path" }
        val result = updated.remoteFile(path)
        check(result.size == size && result.hash == data.checksum) { "Google Drive upload checksum mismatch at $path" }
        return result
    }

    override fun delete(file: RemoteFile) {
        val target = target(file.path, createParents = false)
        val current = checkedFile(target, file)
        val updated = Entry(json(fileRequest(file.id, JSONObject().put("trashed", true), current.etag)))
        check(updated.id == file.id && updated.trashed && !updated.isFolder) {
            "Google Drive did not trash the file at ${file.path}"
        }
    }

    private fun currentRoot(): String {
        val id = songbookId
        check(folder(myDriveId, SONGBOOK, create = false)?.id == id) { "Google Drive Songbook folder changed" }
        return id
    }

    private fun target(path: String, createParents: Boolean): Target {
        val parts = path.split('/')
        require(parts.size >= 2 && parts.first() in libraryFolders && parts.all(::validName)) {
            "Invalid Songbook path"
        }
        var parent = currentRoot()
        for (name in parts.dropLast(1)) {
            parent = folder(parent, name, createParents)?.id
                ?: throw IOException("Google Drive parent folder disappeared at $path")
        }
        return Target(parent, parts.last(), path)
    }

    private fun checkedFile(target: Target, expected: RemoteFile): CurrentFile {
        val child = uniqueChild(target.parent, target.name)
        check(child?.id == expected.id) { "Google Drive file identity changed at ${expected.path}" }
        return execute(fileRequest(expected.id)).use { response ->
            val entry = Entry(JSONObject(response.body.string()))
            entry.checkLocation(target.parent, target.name)
            check(entry.remoteFile(expected.path) == expected) { "Google Drive file changed at ${expected.path}" }
            CurrentFile(entry, response.header("ETag"))
        }
    }

    private fun folder(parent: String, name: String, create: Boolean): Entry? {
        val existing = uniqueChild(parent, name)
        if (existing != null) {
            check(existing.isFolder) { "Google Drive entry named $name must be a folder" }
            return existing
        }
        if (!create) return null
        val metadata = JSONObject().put("name", name).put("mimeType", FOLDER)
            .put("parents", JSONArray().put(parent))
        val url = filesUrl.newBuilder().addQueryParameter("fields", FIELDS).build()
        val created = Entry(json(request().url(url).post(metadata.body()).build()))
        created.checkLocation(parent, name)
        check(created.isFolder && uniqueChild(parent, name)?.id == created.id) {
            "Google Drive folder changed while creating $name"
        }
        return created
    }

    private fun uniqueChild(parent: String, name: String): Entry? {
        val matches = children(parent, name)
        check(matches.size <= 1) { "Duplicate Google Drive entries named $name" }
        return matches.singleOrNull()
    }

    private fun children(parent: String, name: String? = null): List<Entry> {
        val query = "'${queryLiteral(parent)}' in parents and trashed = false" +
            if (name == null) "" else " and name = '${queryLiteral(name)}'"
        val entries = mutableListOf<Entry>()
        val tokens = mutableSetOf<String>()
        var pageToken: String? = null
        do {
            val url = filesUrl.newBuilder().addQueryParameter("q", query)
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("corpora", "user")
                .addQueryParameter("fields", "nextPageToken,incompleteSearch,files($FIELDS)")
                .addQueryParameter("pageSize", "1000")
            pageToken?.let { url.addQueryParameter("pageToken", it) }
            val page = json(request().url(url.build()).build())
            check(!page.optBoolean("incompleteSearch")) { "Google Drive returned an incomplete search" }
            val files = page.getJSONArray("files")
            for (i in 0 until files.length()) {
                val entry = Entry(files.getJSONObject(i))
                entry.checkLocation(parent, name ?: entry.name)
                entries.add(entry)
            }
            pageToken = if (page.isNull("nextPageToken")) null else
                page.getString("nextPageToken").takeIf(String::isNotEmpty)
            check(pageToken == null || tokens.add(pageToken)) { "Google Drive repeated a page token" }
        } while (pageToken != null)
        return entries
    }

    private fun upload(
        metadata: JSONObject,
        data: StreamBody,
        current: CurrentFile?,
        target: Target,
        previous: RemoteFile?,
    ): Entry {
        val multipart = data.contentLength() <= MULTIPART_LIMIT
        val url = uploadUrl.newBuilder().apply { current?.let { addPathSegment(it.entry.id) } }
            .addQueryParameter("uploadType", if (multipart) "multipart" else "resumable")
            .addQueryParameter("fields", FIELDS).build()
        val method = if (current == null) "POST" else "PATCH"
        val uploadRequest = request().url(url).ifMatch(current?.etag)
        if (multipart) {
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(metadata.body()).addPart(data).build()
            return Entry(json(uploadRequest.method(method, body).build()))
        }
        val session = execute(uploadRequest
            .header("X-Upload-Content-Type", data.contentType().toString())
            .header("X-Upload-Content-Length", data.contentLength().toString())
            .method(method, metadata.body()).build()).use { response ->
            response.header("Location")?.let(url::resolve)
        } ?: throw IOException("Google Drive did not return an upload session")
        check(session.scheme == uploadUrl.scheme && session.host == uploadUrl.host &&
            session.port == uploadUrl.port && session.encodedPath in setOf(uploadUrl.encodedPath, url.encodedPath) &&
            !session.queryParameter("upload_id").isNullOrBlank()) {
            "Google Drive returned an invalid upload session URL"
        }
        val latestTarget = target(target.path, createParents = false)
        check(latestTarget == target) { "Google Drive upload parent changed" }
        if (previous != null) checkedFile(target, previous)
        else check(uniqueChild(target.parent, target.name) == null) { "Google Drive upload target appeared" }
        return Entry(json(request().url(session).put(data).build()))
    }

    private fun fileRequest(id: String, metadata: JSONObject? = null, etag: String? = null): Request {
        check(driveId.matches(id)) { "Google Drive returned an invalid entry ID" }
        val url = filesUrl.newBuilder().addPathSegment(id).addQueryParameter("fields", FIELDS).build()
        return request().url(url).ifMatch(etag).apply { metadata?.let { patch(it.body()) } }.build()
    }

    private fun request() = Request.Builder().header("Authorization", "Bearer $accessToken")
    private fun Request.Builder.ifMatch(etag: String?) = apply { etag?.let { header("If-Match", it) } }
    private fun JSONObject.body() = toString().toRequestBody(jsonType)
    private fun json(request: Request) = execute(request).use { JSONObject(it.body.string()) }

    private fun execute(request: Request): Response {
        val response = client.newCall(request).execute()
        if (response.isSuccessful) return response
        response.close()
        throw IOException("Google Drive request failed (HTTP ${response.code})")
    }

    private data class Target(val parent: String, val name: String, val path: String)
    private data class CurrentFile(val entry: Entry, val etag: String?)

    private class Entry(private val data: JSONObject) {
        val id = data.getString("id")
        val name = data.getString("name")
        val trashed = data.getBoolean("trashed")
        private val mimeType = data.getString("mimeType")
        val isFolder = mimeType == FOLDER

        init {
            check(driveId.matches(id)) { "Google Drive returned an invalid entry ID" }
        }

        fun checkLocation(parent: String, expectedName: String) {
            val parents = data.getJSONArray("parents")
            check(parents.length() == 1 && parents.getString(0) == parent && name == expectedName && !trashed) {
                "Google Drive entry is no longer at $expectedName"
            }
        }

        fun remoteFile(path: String): RemoteFile {
            check(!mimeType.startsWith(GOOGLE_MIME)) { "Unsupported Google Drive entry at $path" }
            val revision = data.getString("version")
            val size = data.getLong("size")
            val hash = data.getString("md5Checksum").lowercase()
            check(revision.isNotBlank() && size >= 0 && md5.matches(hash)) {
                "Google Drive metadata is incomplete at $path"
            }
            val modified = if (data.isNull("modifiedTime")) 0L else
                Instant.parse(data.getString("modifiedTime")).toEpochMilli()
            return RemoteFile(path, id, revision, modified, size, hash)
        }
    }

    private class StreamBody(private val input: InputStream, private val size: Long) : RequestBody() {
        lateinit var checksum: String
            private set

        override fun contentType() = binaryType
        override fun contentLength() = size
        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) {
            val digest = MessageDigest.getInstance("MD5")
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var remaining = size
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count <= 0) throw EOFException("Local file shortened during upload")
                remaining -= count
                if (remaining == 0L && input.read() != -1) throw IOException("Local file grew during upload")
                digest.update(buffer, 0, count)
                sink.write(buffer, 0, count)
            }
            if (size == 0L && input.read() != -1) throw IOException("Local file grew during upload")
            checksum = digest.digest().toByteString().hex()
        }
    }

    private companion object {
        const val SONGBOOK = "Songbook"
        const val GOOGLE_MIME = "application/vnd.google-apps."
        const val FOLDER = "${GOOGLE_MIME}folder"
        const val FIELDS = "id,name,mimeType,parents,trashed,version,modifiedTime,size,md5Checksum"
        const val MULTIPART_LIMIT = 5_000_000L
        val apiUrl = "https://www.googleapis.com/drive/v3/".toHttpUrl()
        val filesUrl = apiUrl.newBuilder().addPathSegment("files").build()
        val uploadUrl = "https://www.googleapis.com/upload/drive/v3/files".toHttpUrl()
        val jsonType = "application/json; charset=utf-8".toMediaType()
        val binaryType = "application/octet-stream".toMediaType()
        val md5 = Regex("[0-9a-f]{32}")
        val driveId = Regex("[A-Za-z0-9_-]+")
        val driveClient = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false).build()

        fun validName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
            '/' !in name && '\\' !in name && '\u0000' !in name

        fun queryLiteral(value: String) = value.replace("\\", "\\\\").replace("'", "\\'")
    }
}
