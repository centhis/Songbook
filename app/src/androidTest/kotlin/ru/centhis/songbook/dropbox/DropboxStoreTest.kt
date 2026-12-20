// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.http.HttpRequestor
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.ListFolderContinueErrorException
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.sync.RemoteFile

class DropboxStoreTest {
    private val path = "songs/Artist/Title.txt"
    private val hash = "a".repeat(64)
    private val modified = Instant.parse("2025-01-01T01:00:00Z").toEpochMilli()
    private val file = RemoteFile(path, "id:file", "123456789", modified, 3, hash)

    @Test
    fun listPaginatesManagedFoldersAndUsesCasedNamesAndClientModificationTime() {
        val transport = ScriptedTransport { route, argument ->
            when {
                route == "get_metadata" && argument.contains("\"/songs\"") ->
                    response(folder("songs", "/songs"))
                route == "get_metadata" -> {
                    assertTrue(argument.contains("\"/chords\"") || argument.contains("\"/ukuleleChords\""))
                    missingFolder()
                }
                route == "list_folder" -> {
                    assertTrue(argument.contains("\"path\":\"/songs\""))
                    assertTrue(argument.contains("\"recursive\":true"))
                    response("""{"entries":[${folder("Artist", "/songs/artist")}],"cursor":"next","has_more":true}""")
                }
                route == "continue" -> {
                    assertTrue(argument.contains("\"cursor\":\"next\""))
                    response("""{"entries":[${metadata()}],"cursor":"end","has_more":false}""")
                }
                else -> error("Unexpected route $route")
            }
        }

        assertEquals(listOf(file), transport.store().list())
        assertEquals(listOf("get_metadata", "list_folder", "continue", "get_metadata", "get_metadata"), transport.calls)
    }

    @Test
    fun failedContinuationDoesNotReturnPartialListing() {
        val transport = ScriptedTransport { route, _ ->
            when (route) {
                "get_metadata" -> response(folder("songs", "/songs"))
                "list_folder" -> response("""{"entries":[],"cursor":"next","has_more":true}""")
                "continue" -> response("""{"error":{".tag":"reset"}}""", status = 409)
                else -> error("Unexpected route $route")
            }
        }

        assertThrows(ListFolderContinueErrorException::class.java) { transport.store().list() }
    }

    @Test
    fun listingSeedsEmptyFoldersAndRefreshesPreviouslyKnownParents() {
        val targets = List(3) { "songs/Artist/Set/Title$it.txt" }
        var listingCount = 0
        val transport = ScriptedTransport { route, argument ->
            when (route) {
                "get_metadata" -> when {
                    argument.contains("\"/songs\"") -> response(folder("songs", "/songs"))
                    argument.contains("\"/songs/Artist\"") -> response(folder("Artist", "/songs/artist"))
                    argument.contains("\"/songs/Artist/Set\"") -> response(folder("Set", "/songs/artist/set"))
                    else -> missingFolder()
                }
                "list_folder" -> {
                    val entries = if (listingCount++ == 0) {
                        listOf(folder("Set", "/songs/artist/set"), folder("Artist", "/songs/artist")).joinToString(",")
                    } else ""
                    response("""{"entries":[$entries],"cursor":"end","has_more":false}""")
                }
                "create_folder_v2" -> when {
                    listingCount == 1 || argument.contains("\"/songs\"") -> folderConflict()
                    argument.contains("\"/songs/Artist\"") -> createdFolder("Artist", "/songs/artist")
                    argument.contains("\"/songs/Artist/Set\"") -> createdFolder("Set", "/songs/artist/set")
                    else -> error("Unexpected folder $argument")
                }
                "upload" -> {
                    val target = targets.single { argument.contains("\"/$it\"") }
                    response(metadata(tagged = false, uploadPath = target))
                }
                else -> error("Unexpected route $route")
            }
        }
        val store = transport.store()

        assertTrue(store.list().isEmpty())
        transport.calls.clear()
        store.upload(targets.first(), null, modified, 3, "new".byteInputStream())
        assertEquals(listOf("upload"), transport.calls)

        assertTrue(store.list().isEmpty())
        transport.calls.clear()
        targets.drop(1).forEach { store.upload(it, null, modified, 3, "new".byteInputStream()) }
        assertEquals(listOf("create_folder_v2", "create_folder_v2", "upload", "upload"), transport.calls)
    }

    @Test
    fun concurrentUploadsShareNewParentsAndOverlapTransfers() {
        val targets = List(3) { "songs/Artist/Title$it.txt" }
        val transfers = CountDownLatch(targets.size)
        val transport = ScriptedTransport { route, argument ->
            when (route) {
                "create_folder_v2" -> when {
                    argument.contains("\"/songs\"") -> createdFolder("songs", "/songs")
                    argument.contains("\"/songs/Artist\"") -> createdFolder("Artist", "/songs/artist")
                    else -> error("Unexpected folder $argument")
                }
                "upload" -> {
                    val target = targets.single { argument.contains("\"/$it\"") }
                    transfers.countDown()
                    assertTrue(transfers.await(5, TimeUnit.SECONDS))
                    response(metadata(tagged = false, uploadPath = target))
                }
                else -> error("Unexpected route $route")
            }
        }
        val store = transport.store()
        val workers = Executors.newFixedThreadPool(targets.size)
        try {
            val results = targets.map { target ->
                workers.submit<RemoteFile> { store.upload(target, null, modified, 3, "new".byteInputStream()) }
            }
            assertEquals(targets, results.map { it.get(10, TimeUnit.SECONDS).path })
        } finally {
            workers.shutdownNow()
        }
        assertEquals(listOf("create_folder_v2", "create_folder_v2", "upload", "upload", "upload"), transport.calls)
    }

    @Test
    fun listedParentWithDifferentCaseStillRequiresExactName() {
        val transport = ScriptedTransport { route, argument ->
            when (route) {
                "get_metadata" -> when {
                    argument.contains("\"/songs\"") -> response(folder("songs", "/songs"))
                    argument.contains("\"/songs/artist\"") -> response(folder("Artist", "/songs/artist"))
                    else -> missingFolder()
                }
                "list_folder" -> response(
                    """{"entries":[${folder("Artist", "/songs/artist")}],"cursor":"end","has_more":false}"""
                )
                "create_folder_v2" -> {
                    assertTrue(argument.contains("\"/songs/artist\""))
                    folderConflict()
                }
                else -> error("Unexpected route $route")
            }
        }
        val store = transport.store()

        assertTrue(store.list().isEmpty())
        transport.calls.clear()
        val error = assertThrows(IOException::class.java) {
            store.upload("songs/artist/Title.txt", null, modified, 3, "new".byteInputStream())
        }
        assertEquals("Unexpected Dropbox folder at /songs/artist", error.message)
        assertEquals(listOf("create_folder_v2", "get_metadata"), transport.calls)
    }

    @Test
    fun downloadRejectsAChangedRevisionBeforeWritingBytes() {
        val transport = ScriptedTransport { route, argument ->
            assertEquals("download", route)
            assertTrue(argument.contains("\"/$path\""))
            response("new", headers = mapOf("dropbox-api-result" to listOf(metadata("987654321"))))
        }
        val output = ByteArrayOutputStream()

        assertThrows(IOException::class.java) { transport.store().download(file, output) }
        assertEquals(0, output.size())
    }

    @Test
    fun deleteAlwaysSendsThePlannedRevision() {
        val transport = ScriptedTransport { route, argument ->
            assertEquals("delete_v2", route)
            assertTrue(argument.contains("\"path\":\"/$path\""))
            assertTrue(argument.contains("\"parent_rev\":\"${file.revision}\""))
            response("""{"metadata":${metadata()}}""")
        }

        transport.store().delete(file)
        assertEquals(listOf("delete_v2"), transport.calls)
    }

    @Test
    fun updateUsesStrictConflictAndThePlannedRevisionAndDate() {
        val transport = ScriptedTransport { route, argument ->
            assertEquals("upload", route)
            assertTrue(argument.contains("\"mode\":{\".tag\":\"update\",\"update\":\"${file.revision}\"}"))
            assertTrue(argument.contains("\"strict_conflict\":true"))
            assertTrue(argument.contains("\"client_modified\":\"2025-01-01T01:00:00Z\""))
            response(metadata("987654321", tagged = false))
        }

        val result = transport.store().upload(path, file, modified, 3, "new".byteInputStream())
        assertEquals(file.copy(revision = "987654321"), result)
    }

    @Test
    fun shortInputDoesNotReachTheUploadEndpoint() {
        val transport = ScriptedTransport { route, _ -> error("Unexpected request $route") }

        assertThrows(EOFException::class.java) {
            transport.store().upload(path, file, modified, 3, "no".byteInputStream())
        }
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun largeFileCommitsThePlannedRevisionThroughAnUploadSession() {
        val chunkSize = 8 * 1024 * 1024
        val length = chunkSize + 3
        val transport = ScriptedTransport { route, argument ->
            when (route) {
                "start" -> response("""{"session_id":"test-session"}""")
                "finish" -> {
                    assertTrue(argument.contains("\"session_id\":\"test-session\""))
                    assertTrue(argument.contains("\"offset\":$chunkSize"))
                    assertTrue(argument.contains("\"update\":\"${file.revision}\""))
                    assertTrue(argument.contains("\"strict_conflict\":true"))
                    response(metadata("987654321", tagged = false, size = length))
                }
                else -> error("Unexpected request $route")
            }
        }

        val result = transport.store().upload(path, file, modified, length.toLong(), ByteArray(length).inputStream())
        assertEquals(file.copy(revision = "987654321", size = length.toLong()), result)
        assertEquals(listOf("start", "finish"), transport.calls)
    }

    private fun folder(name: String, lowerPath: String): String =
        """{".tag":"folder","name":"$name","id":"id:folder","path_lower":"$lowerPath"}"""

    private fun createdFolder(name: String, lowerPath: String) =
        response("""{"metadata":${folder(name, lowerPath)}}""")

    private fun folderConflict() = response(
        """{"error":{".tag":"path","path":{".tag":"conflict","conflict":{".tag":"folder"}}}}""",
        status = 409,
    )

    private fun metadata(
        rev: String = file.revision,
        tagged: Boolean = true,
        size: Int = 3,
        uploadPath: String = path,
    ): String {
        val tag = if (tagged) "\".tag\":\"file\"," else ""
        val name = uploadPath.substringAfterLast('/')
        val parent = uploadPath.substringBeforeLast('/').lowercase()
        return """{$tag"name":"$name","id":"id:file","path_lower":"/$parent/${name.lowercase()}",
            "path_display":"/$parent/$name","client_modified":"2025-01-01T01:00:00Z",
            "server_modified":"2025-01-02T01:00:00Z","rev":"$rev","size":$size,"content_hash":"$hash"}"""
    }

    private fun missingFolder() = response("""{"error":{".tag":"path","path":{".tag":"not_found"}}}""", status = 409)

    private fun response(body: String, status: Int = 200, headers: Map<String, List<String>> = emptyMap()) =
        HttpRequestor.Response(status, body.byteInputStream(), headers + ("x-dropbox-request-id" to listOf("test")))

    private class ScriptedTransport(private val respond: (String, String) -> Response) : HttpRequestor() {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

        fun store(): DropboxStore {
            val config = DbxRequestConfig.newBuilder("SongbookTest").withHttpRequestor(this).build()
            return DropboxStore(DbxClientV2(config, "test-token"))
        }

        override fun doGet(url: String, headers: Iterable<Header>): Response = error("Unexpected GET $url")

        override fun startPut(url: String, headers: Iterable<Header>): Uploader = error("Unexpected PUT $url")

        override fun startPostInStreamingMode(url: String, headers: Iterable<Header>): Uploader = startPost(url, headers)

        override fun startPost(url: String, headers: Iterable<Header>): Uploader {
            val route = url.substringAfterLast('/')
            calls.add(route)
            return object : Uploader() {
                private val buffer = ByteArrayOutputStream()
                override fun getBody() = buffer
                override fun close() = Unit
                override fun abort() = Unit
                override fun finish(): Response {
                    val argument = headers.firstOrNull { it.key.equals("Dropbox-API-Arg", ignoreCase = true) }?.value
                    return respond(route, argument ?: buffer.toString(Charsets.UTF_8.name()))
                }
            }
        }
    }
}
