// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeechModelArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun extractsExpectedModelDirectory() {
        val staging = temp.newFolder("stage")
        val archive = archive("model/am/final.mdl", "model/conf/model.conf")
        val model = extractSpeechModel(archive, staging, "model")
        assertEquals(staging.resolve("model").canonicalFile, model)
        assertEquals("model/am/final.mdl", model.resolve("am/final.mdl").readText())
        assertEquals("model/conf/model.conf", model.resolve("conf/model.conf").readText())
    }

    @Test fun rejectsTraversalOutsideModelDirectory() {
        val staging = temp.newFolder("stage")
        val archive = archive("model/../outside.txt")
        assertThrows(IOException::class.java) { extractSpeechModel(archive, staging, "model") }
        assertFalse(staging.resolve("outside.txt").exists())
    }

    @Test fun rejectsUnexpectedRoot() {
        val staging = temp.newFolder("stage")
        val archive = archive("another/am/final.mdl")
        assertThrows(IOException::class.java) { extractSpeechModel(archive, staging, "model") }
        assertFalse(staging.resolve("another").exists())
    }

    @Test fun rejectsIncompleteModel() {
        val staging = temp.newFolder("stage")
        val archive = archive("model/am/final.mdl")
        assertThrows(IOException::class.java) { extractSpeechModel(archive, staging, "model") }
    }

    private fun archive(vararg paths: String): InputStream {
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            paths.forEach { path ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(path.toByteArray())
                zip.closeEntry()
            }
        }
        return archive.toByteArray().inputStream()
    }
}
