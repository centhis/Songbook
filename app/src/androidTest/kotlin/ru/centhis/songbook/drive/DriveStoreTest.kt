package ru.centhis.songbook.drive

import java.io.ByteArrayOutputStream
import java.time.Instant
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.sync.RemoteFile

class DriveStoreTest {
    @Test
    fun identifiesAccountAndListsOnlyManagedTreeAcrossPages() {
        val fake = FakeDrive()
        val drive = fake.store()
        assertTrue(fake.requests.isEmpty())
        assertEquals("drive:permission-id:songbook-id", drive.accountKey)

        fake.route = { request ->
            if (request.url.queryParameter("q") == children("songs-id")) {
                if (request.url.queryParameter("pageToken") == null) page(next = "page-2")
                else page(blob())
            } else null
        }
        assertEquals(listOf(track), drive.list())
    }

    @Test
    fun rejectsPartialListsDuplicateNamesAndShortcuts() {
        val fake = FakeDrive()
        val drive = fake.store()
        val invalidPages = listOf(
            page().put("incompleteSearch", true),
            page(blob(), blob(id = "another-id")),
            page(entry("shortcut-id", "link", "songs-id", "application/vnd.google-apps.shortcut")),
            page(blob(name = "../unsafe")),
        )
        for (invalid in invalidPages) {
            fake.route = { request -> invalid.takeIf { request.url.queryParameter("q") == children("songs-id") } }
            assertThrows(IllegalStateException::class.java) { drive.list() }
        }
    }

    @Test
    fun refusesToTrashChangedFilesAndFolders() {
        val fake = FakeDrive()
        val drive = fake.store()
        val changed = listOf(
            blob().put("version", "2"),
            blob().put("parents", JSONArray().put("outside-id")),
            folder("track-id", "track.txt", "songs-id"),
        )
        for (metadata in changed) {
            fake.route = { request -> metadata.takeIf { request.url.encodedPath.endsWith("/track-id") } }
            assertThrows(IllegalStateException::class.java) { drive.delete(track) }
        }
        assertTrue(fake.requests.all { it.method == "GET" })
    }

    @Test
    fun trashesAStillCurrentFileWithItsConditionalHeader() {
        val fake = FakeDrive()
        fake.route = { request ->
            if (request.method == "PATCH" && request.url.encodedPath == "/drive/v3/files/track-id") {
                assertEquals("\"version-1\"", request.header("If-Match"))
                assertTrue(JSONObject(requestBody(request)).getBoolean("trashed"))
                blob().put("trashed", true)
            } else null
        }
        fake.store().delete(track)
        assertEquals(1, fake.requests.count { it.method == "PATCH" })
    }

    @Test
    fun downloadsAndVerifiesContents() {
        val fake = FakeDrive()
        var body = "abc"
        fake.route = { request -> body.takeIf { request.url.queryParameter("alt") == "media" } }
        val drive = fake.store()
        val output = ByteArrayOutputStream()
        drive.download(track, output)
        assertArrayEquals(contents, output.toByteArray())
        body = "bad"
        assertThrows(IllegalStateException::class.java) { drive.download(track, ByteArrayOutputStream()) }
    }

    @Test
    fun uploadsEditedFileWithOriginalTimestampAndStreamsTheBody() {
        val fake = FakeDrive()
        fake.route = { request ->
            if (request.url.queryParameter("uploadType") == "multipart") {
                assertEquals("PATCH", request.method)
                assertEquals("/upload/drive/v3/files/track-id", request.url.encodedPath)
                assertEquals("\"version-1\"", request.header("If-Match"))
                assertTrue(request.body!!.contentType().toString().startsWith("multipart/related;"))
                val body = requestBody(request)
                assertTrue(body.contains("\"modifiedTime\":\"$timestamp\""))
                assertTrue(body.contains("\r\n\r\nabc\r\n"))
                blob().put("version", "2")
            } else null
        }
        assertEquals(track.copy(revision = "2"), fake.store().upload(
            track.path, track, track.modified, track.size, contents.inputStream(),
        ))
    }

    @Test
    fun createsMissingNestedFoldersAndUploadsIntoTheSelectedParent() {
        val fake = FakeDrive()
        var nestedCreated = false
        val nested = folder("nested-id", "Artist", "songs-id")
        fake.route = { request ->
            when {
                request.url.queryParameter("q") == children("songs-id", "Artist") ->
                    if (nestedCreated) page(nested) else page()
                request.url.queryParameter("q") == children("nested-id", "track.txt") -> page()
                request.url.encodedPath == "/drive/v3/files" && request.method == "POST" -> {
                    val metadata = JSONObject(requestBody(request))
                    assertEquals("Artist", metadata.getString("name"))
                    assertEquals("songs-id", metadata.getJSONArray("parents").getString(0))
                    nestedCreated = true
                    nested
                }
                request.url.queryParameter("uploadType") == "multipart" -> {
                    assertEquals("POST", request.method)
                    assertEquals("/upload/drive/v3/files", request.url.encodedPath)
                    assertTrue(requestBody(request).contains("\"parents\":[\"nested-id\"]"))
                    blob().put("parents", JSONArray().put("nested-id"))
                }
                else -> null
            }
        }
        val path = "songs/Artist/track.txt"
        assertEquals(track.copy(path = path), fake.store().upload(
            path, null, track.modified, track.size, contents.inputStream(),
        ))
    }

    @Test
    fun uploadsLargeFilesThroughTheDriveSession() {
        val fake = FakeDrive()
        fake.sessionLocation = "https://www.googleapis.com/upload/drive/v3/files?upload_id=test"
        val data = ByteArray(5_000_001) { (it % 256).toByte() }
        val digest = data.toByteString().md5().hex()
        fake.route = { request ->
            when {
                request.url.queryParameter("uploadType") == "resumable" -> {
                    assertEquals("PATCH", request.method)
                    assertEquals(data.size.toString(), request.header("X-Upload-Content-Length"))
                    assertEquals(timestamp.toString(), JSONObject(requestBody(request)).getString("modifiedTime"))
                    ""
                }
                request.url.queryParameter("upload_id") == "test" -> {
                    assertEquals("PUT", request.method)
                    val buffer = Buffer().apply { request.body!!.writeTo(this) }
                    assertEquals(digest, buffer.readByteString().md5().hex())
                    blob().put("version", "2").put("size", data.size.toString()).put("md5Checksum", digest)
                }
                else -> null
            }
        }
        assertEquals(track.copy(revision = "2", size = data.size.toLong(), hash = digest), fake.store().upload(
            track.path, track, track.modified, data.size.toLong(), data.inputStream(),
        ))
    }

    @Test
    fun refusesLargeUploadSessionOutsideTheDriveEndpoint() {
        val fake = FakeDrive()
        fake.sessionLocation = "https://elsewhere.example/upload/drive/v3/files?upload_id=test"
        assertThrows(IllegalStateException::class.java) {
            fake.store().upload(track.path, track, track.modified, 5_000_001, contents.inputStream())
        }
        assertTrue(fake.requests.none { it.method == "PUT" })
    }

    private class FakeDrive {
        val requests = mutableListOf<Request>()
        var route: (Request) -> Any? = { null }
        var sessionLocation: String? = null

        fun store(): DriveStore {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests.add(request)
                assertEquals("www.googleapis.com", request.url.host)
                assertEquals("Bearer fake-token", request.header("Authorization"))
                val body = route(request) ?: defaultRoute(request)
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(body.toString().toResponseBody())
                    .apply {
                        if (request.url.encodedPath.endsWith("/track-id")) header("ETag", "\"version-1\"")
                        if (request.url.queryParameter("uploadType") == "resumable") {
                            header("Location", requireNotNull(sessionLocation))
                        }
                    }.build()
            }.build()
            return DriveStore("fake-token", client)
        }

        private fun defaultRoute(request: Request): Any = when {
            request.url.encodedPath == "/drive/v3/about" ->
                JSONObject().put("user", JSONObject().put("permissionId", "permission-id"))
            request.url.encodedPath == "/drive/v3/files/root" -> JSONObject().put("id", "root-id")
            request.url.queryParameter("uploadType") == "resumable" -> ""
            request.url.encodedPath == "/drive/v3/files/track-id" && request.method == "GET" -> blob()
            request.url.encodedPath == "/drive/v3/files" && request.method == "GET" ->
                when (val query = request.url.queryParameter("q")) {
                    children("root-id", "Songbook") -> page(folder("songbook-id", "Songbook", "root-id"))
                    children("songbook-id", "songs") -> page(folder("songs-id", "songs", "songbook-id"))
                    children("songbook-id", "chords"), children("songbook-id", "ukuleleChords") -> page()
                    children("songs-id", "track.txt") -> page(blob())
                    else -> error("Unexpected Google Drive query $query")
                }
            else -> error("Unexpected Google Drive request $request")
        }
    }

    private companion object {
        val contents = "abc".encodeToByteArray()
        val hash = contents.toByteString().md5().hex()
        val timestamp = Instant.parse("2026-12-16T14:00:00Z")
        val track = RemoteFile("songs/track.txt", "track-id", "1", timestamp.toEpochMilli(), 3, hash)

        fun children(parent: String, name: String? = null) = "'$parent' in parents and trashed = false" +
            if (name == null) "" else " and name = '$name'"

        fun page(vararg entries: JSONObject, next: String? = null) =
            JSONObject().put("files", JSONArray(entries.toList())).put("nextPageToken", next)

        fun entry(id: String, name: String, parent: String, type: String) =
            JSONObject().put("id", id).put("name", name).put("mimeType", type).put("trashed", false)
                .put("parents", JSONArray().put(parent))

        fun folder(id: String, name: String, parent: String) =
            entry(id, name, parent, "application/vnd.google-apps.folder")

        fun blob(id: String = "track-id", name: String = "track.txt") =
            entry(id, name, "songs-id", "application/octet-stream")
                .put("version", "1").put("modifiedTime", timestamp.toString())
                .put("size", "3").put("md5Checksum", hash)

        fun requestBody(request: Request) = Buffer().apply { request.body!!.writeTo(this) }.readUtf8()
    }
}
