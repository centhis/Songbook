// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.drive

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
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
    private val creationLocks = Array(32) { Any() }
    @Volatile private var listedFolders: ConcurrentHashMap<String, String>? = null

    private val myDriveId by lazy {
        json(fileRequest("root")).getString("id")
    }
    // A replacement Songbook folder needs its own deletion history.
    private val songbookId by lazy {
        folder(myDriveId, SONGBOOK, create = true)!!.id
    }
    val account: DriveAccount by lazy {
        val about = apiUrl.newBuilder().addPathSegment("about")
            .addQueryParameter("fields", "user(permissionId,emailAddress)").build()
        val user = json(request().url(about).build()).getJSONObject("user")
        DriveAccount(user.getString("permissionId"), user.getString("emailAddress"))
    }
    override val accountKey: String get() = "drive:${account.id}:$songbookId"

    override fun list(): List<RemoteFile> {
        listedFolders = null
        val root = currentRoot()
        val pending = ArrayDeque<Pair<String, String>>()
        val visited = mutableSetOf(root)
        val folders = mutableMapOf<String, String>()
        val libraries = mutableSetOf<String>()
        for (entry in children(listOf(root), libraryFolders)) {
            check(libraries.add(entry.name)) { "Duplicate Google Drive entries named ${entry.name}" }
            check(entry.isFolder) { "Google Drive entry named ${entry.name} must be a folder" }
            check(visited.add(entry.id)) { "Google Drive entry appears more than once at ${entry.name}" }
            folders[entry.name] = entry.id
            pending.addLast(entry.name to entry.id)
        }
        val result = mutableListOf<RemoteFile>()
        while (pending.isNotEmpty()) {
            val batch = List(minOf(pending.size, LIST_PARENT_BATCH_SIZE)) { pending.removeFirst() }
            val entries = children(batch.map { it.second }).groupBy(Entry::parent)
            for ((path, id) in batch) {
                val names = mutableSetOf<String>()
                for (child in entries[id].orEmpty()) {
                    check(validName(child.name)) { "Invalid Google Drive name in $path" }
                    check(names.add(child.name)) { "Duplicate Google Drive entry at $path/${child.name}" }
                    val childPath = "$path/${child.name}"
                    check(visited.add(child.id)) { "Google Drive entry appears more than once at $childPath" }
                    if (child.isFolder) {
                        folders[childPath] = child.id
                        pending.addLast(childPath to child.id)
                    } else result.add(child.remoteFile(childPath))
                }
            }
        }
        listedFolders = ConcurrentHashMap(folders)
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
            check(target.child == null) { "Google Drive entry appeared at $path" }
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
        val folders = listedFolders
        if (folders != null) listedTarget(path, parts, folders)?.let { return it }
        var parent = currentRoot()
        var prefix = ""
        for (name in parts.dropLast(1)) {
            prefix = if (prefix.isEmpty()) name else "$prefix/$name"
            val expected = folders?.get(prefix)
            val entry = folder(parent, name, createParents && expected == null)
            check(expected == null || entry?.id == expected) { "Google Drive parent folder changed at $path" }
            parent = entry?.id ?: throw IOException("Google Drive parent folder disappeared at $path")
            val known = folders?.putIfAbsent(prefix, parent)
            check(known == null || known == parent) { "Google Drive parent folder changed at $path" }
        }
        val name = parts.last()
        return Target(parent, name, path, uniqueChild(parent, name))
    }

    private fun listedTarget(path: String, parts: List<String>, folders: Map<String, String>): Target? {
        if (parts.size > LIST_PARENT_BATCH_SIZE) return null
        if (folders.isEmpty()) return null
        // Folder IDs from the listing only determine which exact memberships to verify.
        var parent = songbookId
        val ancestors = linkedMapOf(Location(myDriveId, SONGBOOK) to parent)
        var prefix = ""
        for (name in parts.dropLast(1)) {
            prefix = if (prefix.isEmpty()) name else "$prefix/$name"
            val id = folders[prefix] ?: return null
            ancestors[Location(parent, name)] = id
            parent = id
        }
        val leaf = Location(parent, parts.last())
        val locations = ancestors.keys + leaf
        val query = anyOf(locations.map(Location::condition)) + " and trashed = false"
        if (filesUrl.newBuilder().addQueryParameter("q", query).build().encodedQuery!!.length > MAX_BATCH_QUERY_LENGTH) {
            return null
        }
        val matches = mutableMapOf<Location, Entry>()
        for (entry in entries(query, LOCATION_FIELDS)) {
            val location = Location(entry.parent, entry.name)
            check(!entry.trashed && location in locations) { "Google Drive entry is no longer at ${entry.name}" }
            check(matches.put(location, entry) == null) { "Duplicate Google Drive entries named ${entry.name}" }
        }
        for ((location, id) in ancestors) {
            val entry = matches[location]
            check(entry != null && entry.id == id && entry.isFolder) { "Google Drive parent folder changed at $path" }
        }
        return Target(parent, leaf.name, path, matches[leaf])
    }

    private fun checkedFile(target: Target, expected: RemoteFile): CurrentFile {
        check(target.child?.id == expected.id) { "Google Drive file identity changed at ${expected.path}" }
        return execute(fileRequest(expected.id)).use { response ->
            val entry = Entry(JSONObject(response.body.string()))
            entry.checkLocation(target.parent, target.name)
            check(entry.remoteFile(expected.path) == expected) { "Google Drive file changed at ${expected.path}" }
            CurrentFile(entry, response.header("ETag"))
        }
    }

    private fun folder(parent: String, name: String, create: Boolean): Entry? {
        if (!create) return findFolder(parent, name)
        val lockIndex = Math.floorMod(31 * parent.hashCode() + name.hashCode(), creationLocks.size)
        return synchronized(creationLocks[lockIndex]) {
            findFolder(parent, name) ?: createFolder(parent, name)
        }
    }

    private fun findFolder(parent: String, name: String): Entry? = uniqueChild(parent, name)?.also {
        check(it.isFolder) { "Google Drive entry named $name must be a folder" }
    }

    private fun createFolder(parent: String, name: String): Entry {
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
        val matches = children(listOf(parent), setOf(name))
        check(matches.size <= 1) { "Duplicate Google Drive entries named $name" }
        return matches.singleOrNull()
    }

    private fun children(parents: List<String>, names: Set<String> = emptySet()): List<Entry> {
        val parentSet = parents.toSet()
        val query = anyOf(parents.map { "'${queryLiteral(it)}' in parents" }) + " and trashed = false" +
            if (names.isEmpty()) "" else " and " + anyOf(names.map { "name = '${queryLiteral(it)}'" })
        return entries(query, if (names.isEmpty()) FIELDS else LOCATION_FIELDS).onEach { entry ->
            check(!entry.trashed && entry.parent in parentSet && (names.isEmpty() || entry.name in names)) {
                "Google Drive entry is no longer at ${entry.name}"
            }
        }
    }

    private fun entries(query: String, fields: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        val tokens = mutableSetOf<String>()
        var pageToken: String? = null
        do {
            val url = filesUrl.newBuilder().addQueryParameter("q", query)
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("corpora", "user")
                .addQueryParameter("fields", "nextPageToken,incompleteSearch,files($fields)")
                .addQueryParameter("pageSize", "1000")
            pageToken?.let { url.addQueryParameter("pageToken", it) }
            val page = json(request().url(url.build()).build())
            check(!page.optBoolean("incompleteSearch")) { "Google Drive returned an incomplete search" }
            val files = page.getJSONArray("files")
            for (i in 0 until files.length()) {
                entries.add(Entry(files.getJSONObject(i)))
            }
            pageToken = if (page.isNull("nextPageToken")) null else
                page.getString("nextPageToken").takeIf(String::isNotEmpty)
            check(pageToken == null || tokens.add(pageToken)) { "Google Drive repeated a page token" }
        } while (pageToken != null)
        return entries
    }

    private fun anyOf(clauses: List<String>): String =
        if (clauses.size == 1) clauses.single() else clauses.joinToString(" or ", "(", ")")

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
        check(latestTarget.parent == target.parent) { "Google Drive upload parent changed" }
        if (previous != null) checkedFile(latestTarget, previous)
        else check(latestTarget.child == null) { "Google Drive upload target appeared" }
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
        for (attempt in 0..GET_RETRIES) {
            val retry = request.method == "GET" && attempt < GET_RETRIES
            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                if (!retry || (error !is SocketTimeoutException && error !is SocketException &&
                        error !is UnknownHostException)) throw error
                waitToRetry(250L shl attempt)
                continue
            }
            if (response.isSuccessful) return response
            val code = response.code
            val retryAfter = response.header("Retry-After")
            response.close()
            if (!retry || (code != 429 && code !in 500..599)) {
                throw IOException("Google Drive request failed (HTTP $code)")
            }
            val delay = retryDelay(retryAfter) ?: (250L shl attempt)
            if (delay > MAX_RETRY_DELAY_MS) throw IOException("Google Drive request failed (HTTP $code)")
            waitToRetry(delay)
        }
        error("Google Drive request attempts exhausted")
    }

    private fun retryDelay(retryAfter: String?): Long? {
        val value = retryAfter?.trim() ?: return null
        value.toLongOrNull()?.let { return it.coerceIn(0, MAX_RETRY_DELAY_MS / 1000 + 1) * 1000 }
        return try {
            (ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() -
                System.currentTimeMillis()).coerceAtLeast(0)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun waitToRetry(delay: Long) {
        try {
            Thread.sleep(delay)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Google Drive request interrupted", error)
        }
    }

    private data class Target(val parent: String, val name: String, val path: String, val child: Entry?)
    private data class Location(val parent: String, val name: String) {
        fun condition() = "('${queryLiteral(parent)}' in parents and name = '${queryLiteral(name)}')"
    }
    private data class CurrentFile(val entry: Entry, val etag: String?)

    private class Entry(private val data: JSONObject) {
        val id = data.getString("id")
        val name = data.getString("name")
        val trashed = data.getBoolean("trashed")
        val parent: String get() {
            val parents = data.getJSONArray("parents")
            check(parents.length() == 1) { "Google Drive entry must have one parent" }
            return parents.getString(0)
        }
        private val mimeType = data.getString("mimeType")
        val isFolder = mimeType == FOLDER

        init {
            check(driveId.matches(id)) { "Google Drive returned an invalid entry ID" }
        }

        fun checkLocation(parent: String, expectedName: String) {
            check(this.parent == parent && name == expectedName && !trashed) {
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
        const val LOCATION_FIELDS = "id,name,mimeType,parents,trashed"
        const val FIELDS = "$LOCATION_FIELDS,version,modifiedTime,size,md5Checksum"
        const val MULTIPART_LIMIT = 5_000_000L
        const val LIST_PARENT_BATCH_SIZE = 10
        const val MAX_BATCH_QUERY_LENGTH = 4_096
        const val GET_RETRIES = 2
        const val MAX_RETRY_DELAY_MS = 5_000L
        val apiUrl = "https://www.googleapis.com/drive/v3/".toHttpUrl()
        val filesUrl = apiUrl.newBuilder().addPathSegment("files").build()
        val uploadUrl = "https://www.googleapis.com/upload/drive/v3/files".toHttpUrl()
        val jsonType = "application/json; charset=utf-8".toMediaType()
        val binaryType = "application/octet-stream".toMediaType()
        val md5 = Regex("[0-9a-f]{32}")
        val driveId = Regex("[A-Za-z0-9_-]+")
        val driveClient = OkHttpClient.Builder()
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()

        fun validName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
            '/' !in name && '\\' !in name && '\u0000' !in name

        fun queryLiteral(value: String) = value.replace("\\", "\\\\").replace("'", "\\'")
    }
}
