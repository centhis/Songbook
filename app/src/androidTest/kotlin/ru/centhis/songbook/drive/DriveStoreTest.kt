// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.drive

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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
    fun accountSelectionOnlyReadsIdentityAndNeverCreatesFolders() {
        val fake = FakeDrive()
        val account = fake.store().account
        assertEquals("test@example.com", account.email)
        val request = fake.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/drive/v3/about", request.url.encodedPath)
        assertEquals("user(permissionId,emailAddress)", request.url.queryParameter("fields"))
    }

    @Test
    fun identifiesAccountAndListsOnlyManagedTreeAcrossPages() {
        val fake = FakeDrive()
        val drive = fake.store()
        assertTrue(fake.requests.isEmpty())
        assertEquals("drive:permission-id:songbook-id", drive.accountKey)
        assertEquals("test@example.com", drive.account.email)
        assertEquals(1, fake.requests.count { it.url.encodedPath == "/drive/v3/about" })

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
    fun listsThreeLibrariesAndThreeNestedFoldersInFourRequestsInsteadOfTen() {
        val fake = FakeDrive()
        val drive = fake.store()
        val chords = folder("chords-id", "chords", "songbook-id")
        val ukulele = folder("ukulele-id", "ukuleleChords", "songbook-id")
        val nested = listOf(
            folder("artist-id", "Artist", "songs-id"),
            folder("guitar-id", "Guitar", "chords-id"),
            folder("uke-id", "Uke", "ukulele-id"),
        )
        val firstLevel = parentBatch("songs-id", "chords-id", "ukulele-id")
        val secondLevel = parentBatch("artist-id", "guitar-id", "uke-id")
        fake.route = { request ->
            when (request.url.queryParameter("q")) {
                libraries -> page(songs(), chords, ukulele)
                firstLevel -> page(*nested.toTypedArray())
                secondLevel -> page(blob().put("parents", JSONArray().put("artist-id")))
                else -> null
            }
        }
        drive.accountKey
        fake.requests.clear()

        assertEquals(listOf(track.copy(path = "songs/Artist/track.txt")), drive.list())
        assertEquals(listOf(children("root-id", "Songbook"), libraries, firstLevel, secondLevel),
            fake.requests.map { it.url.queryParameter("q") })
    }

    @Test
    fun validatesNestedDownloadInThreeRequestsInsteadOfSixAndRejectsMovesAndDuplicates() {
        val fake = FakeDrive()
        val drive = fake.store()
        val artist = folder("artist-id", "Artist", "songs-id")
        val artistTrack = blob().put("parents", JSONArray().put("artist-id"))
        val lookup = locationBatch(
            "root-id" to "Songbook", "songbook-id" to "songs", "songs-id" to "Artist", "artist-id" to "track.txt",
        )
        var artistMatches = listOf(artist)
        fake.route = { request ->
            when {
                request.url.queryParameter("q") == children("songs-id") -> page(artist)
                request.url.queryParameter("q") == children("artist-id") -> page(artistTrack)
                request.url.queryParameter("q") == lookup -> {
                    assertEquals("nextPageToken,incompleteSearch,files(id,name,mimeType,parents,trashed)",
                        request.url.queryParameter("fields"))
                    page(songbook(), songs(), artistTrack, *artistMatches.toTypedArray())
                }
                request.url.queryParameter("alt") == "media" -> "abc"
                request.url.encodedPath == "/drive/v3/files/track-id" -> artistTrack
                else -> null
            }
        }
        val file = drive.list().single()
        fake.requests.clear()
        val output = ByteArrayOutputStream()
        drive.download(file, output)
        assertArrayEquals(contents, output.toByteArray())
        assertEquals(3, fake.requests.size)
        assertEquals(lookup, fake.requests.first().url.queryParameter("q"))

        for (invalid in listOf(emptyList(), listOf(artist, folder("duplicate-id", "Artist", "songs-id")))) {
            artistMatches = invalid
            fake.requests.clear()
            assertThrows(IllegalStateException::class.java) { drive.download(file, ByteArrayOutputStream()) }
            assertEquals(listOf(lookup), fake.requests.map { it.url.queryParameter("q") })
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
    fun retriesTransientReadsWithoutReplayingMutations() {
        val fake = FakeDrive()
        var metadataAttempts = 0
        fake.status = { request ->
            when {
                request.method == "PATCH" -> 503
                request.url.encodedPath.endsWith("/track-id") -> when (++metadataAttempts) {
                    1 -> throw SocketTimeoutException()
                    2 -> 429
                    else -> 200
                }
                else -> 200
            }
        }

        assertThrows(IOException::class.java) { fake.store().delete(track) }
        assertEquals(3, metadataAttempts)
        assertEquals(1, fake.requests.count { it.method == "PATCH" })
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
        val siblingLookup = locationBatch(
            "root-id" to "Songbook", "songbook-id" to "songs", "songs-id" to "Artist", "nested-id" to "sibling.txt",
        )
        fake.route = { request ->
            when {
                request.url.queryParameter("q") == children("songs-id") -> page()
                request.url.queryParameter("q") == children("songs-id", "Artist") ->
                    if (nestedCreated) page(nested) else page()
                request.url.queryParameter("q") == children("nested-id", "track.txt") -> page()
                request.url.queryParameter("q") == siblingLookup -> page(songbook(), songs(), nested)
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
                    val body = requestBody(request)
                    assertTrue(body.contains("\"parents\":[\"nested-id\"]"))
                    val entry = if (body.contains("\"sibling.txt\"")) blob("sibling-id", "sibling.txt") else blob()
                    entry.put("parents", JSONArray().put("nested-id"))
                }
                else -> null
            }
        }
        val path = "songs/Artist/track.txt"
        val drive = fake.store()
        assertTrue(drive.list().isEmpty())
        assertEquals(track.copy(path = path), drive.upload(
            path, null, track.modified, track.size, contents.inputStream(),
        ))
        fake.requests.clear()
        assertEquals("sibling-id", drive.upload(
            "songs/Artist/sibling.txt", null, track.modified, track.size, contents.inputStream(),
        ).id)
        assertEquals(2, fake.requests.size)
        assertEquals(siblingLookup, fake.requests.first().url.queryParameter("q"))
    }

    @Test
    fun parallelUploadsCreateTheirSharedParentOnce() {
        val fake = FakeDrive()
        val drive = fake.store()
        drive.accountKey
        val creating = CountDownLatch(1)
        val secondUploadStarted = CountDownLatch(1)
        var nestedCreated = false
        val nested = folder("nested-id", "Artist", "songs-id")
        fake.route = { request ->
            when {
                request.url.queryParameter("q") == children("root-id", "Songbook") -> {
                    if (creating.count == 0L) secondUploadStarted.countDown()
                    page(songbook())
                }
                request.url.queryParameter("q") == children("songs-id", "Artist") ->
                    if (nestedCreated) page(nested) else page()
                request.url.queryParameter("q") in setOf(children("nested-id", "a.txt"), children("nested-id", "b.txt")) -> page()
                request.url.encodedPath == "/drive/v3/files" && request.method == "POST" -> {
                    creating.countDown()
                    assertTrue(secondUploadStarted.await(5, TimeUnit.SECONDS))
                    nestedCreated = true
                    nested
                }
                request.url.queryParameter("uploadType") == "multipart" -> {
                    val name = if (requestBody(request).contains("\"a.txt\"")) "a.txt" else "b.txt"
                    blob(id = name.substringBefore('.'), name = name).put("parents", JSONArray().put("nested-id"))
                }
                else -> null
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<RemoteFile> {
                drive.upload("songs/Artist/a.txt", null, track.modified, track.size, contents.inputStream())
            }
            assertTrue(creating.await(5, TimeUnit.SECONDS))
            val second = executor.submit<RemoteFile> {
                drive.upload("songs/Artist/b.txt", null, track.modified, track.size, contents.inputStream())
            }
            assertEquals("a", first.get(5, TimeUnit.SECONDS).id)
            assertEquals("b", second.get(5, TimeUnit.SECONDS).id)
            assertEquals(1, fake.requests.count { it.url.encodedPath == "/drive/v3/files" && it.method == "POST" })
        } finally {
            executor.shutdownNow()
        }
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
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        var route: (Request) -> Any? = { null }
        var status: (Request) -> Int = { 200 }
        var sessionLocation: String? = null

        fun store(): DriveStore {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests.add(request)
                assertEquals("www.googleapis.com", request.url.host)
                assertEquals("Bearer fake-token", request.header("Authorization"))
                val code = status(request)
                val body = if (code == 200) route(request) ?: defaultRoute(request) else ""
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Fake Drive").body(body.toString().toResponseBody())
                    .apply {
                        if (code != 200) header("Retry-After", "0")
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
                JSONObject().put("user", JSONObject().put("permissionId", "permission-id").put("emailAddress", "test@example.com"))
            request.url.encodedPath == "/drive/v3/files/root" -> JSONObject().put("id", "root-id")
            request.url.queryParameter("uploadType") == "resumable" -> ""
            request.url.encodedPath == "/drive/v3/files/track-id" && request.method == "GET" -> blob()
            request.url.encodedPath == "/drive/v3/files" && request.method == "GET" ->
                when (val query = request.url.queryParameter("q")) {
                    children("root-id", "Songbook") -> page(songbook())
                    children("songbook-id", "songs"), libraries -> page(songs())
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
        val libraries = "'songbook-id' in parents and trashed = false and " +
            "(name = 'songs' or name = 'chords' or name = 'ukuleleChords')"

        fun children(parent: String, name: String? = null) = "'$parent' in parents and trashed = false" +
            if (name == null) "" else " and name = '$name'"

        fun parentBatch(vararg parents: String) =
            parents.joinToString(" or ", "(", ") and trashed = false") { "'$it' in parents" }

        fun locationBatch(vararg locations: Pair<String, String>) =
            locations.joinToString(" or ", "(", ") and trashed = false") { (parent, name) ->
                "('$parent' in parents and name = '$name')"
            }

        fun page(vararg entries: JSONObject, next: String? = null) =
            JSONObject().put("files", JSONArray(entries.toList())).put("nextPageToken", next)

        fun entry(id: String, name: String, parent: String, type: String) =
            JSONObject().put("id", id).put("name", name).put("mimeType", type).put("trashed", false)
                .put("parents", JSONArray().put(parent))

        fun folder(id: String, name: String, parent: String) =
            entry(id, name, parent, "application/vnd.google-apps.folder")

        fun songbook() = folder("songbook-id", "Songbook", "root-id")

        fun songs() = folder("songs-id", "songs", "songbook-id")

        fun blob(id: String = "track-id", name: String = "track.txt") =
            entry(id, name, "songs-id", "application/octet-stream")
                .put("version", "1").put("modifiedTime", timestamp.toString())
                .put("size", "3").put("md5Checksum", hash)

        fun requestBody(request: Request) = Buffer().apply { request.body!!.writeTo(this) }.readUtf8()
    }
}
