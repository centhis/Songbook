// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import ru.centhis.songbook.R
import ru.centhis.songbook.data.SettingsContract

class DropboxCredentialsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun localUpdateKeepsCredentialsAndOtherSettings() = withCredentials { storage, settings, directory ->
        assertTrue(storage.migrate())
        assertEquals("old-token", storage.load())
        assertEquals("old-token", directory.resolve("dropbox-credential").readText())
        assertEquals(mapOf(SettingsContract.THEME_MODE to 2), settings.all)

        assertTrue(storage.save("new-token"))
        assertTrue(storage.migrate())
        assertEquals("new-token", storage.load())
        assertTrue(settings.edit().putString("credential", "stale-token").commit())
        assertTrue(storage.prepareForBackup())
        assertEquals("new-token", storage.load())
        assertEquals(mapOf(SettingsContract.THEME_MODE to 2), settings.all)
    }

    @Test fun backupBeforeFirstLaunchMigratesLegacyCredential() = withCredentials { storage, settings, _ ->
        assertTrue(storage.prepareForBackup())
        assertEquals("old-token", storage.load())
        assertEquals(mapOf(SettingsContract.THEME_MODE to 2), settings.all)
    }

    @Test fun restoringOldSettingsDoesNotAuthorizeDropbox() = withCredentials { storage, settings, _ ->
        // The backup agent calls removeLegacy after the system restores the old settings file.
        assertTrue(storage.removeLegacy())
        assertTrue(storage.migrate())
        assertNull(storage.load())
        assertEquals(mapOf(SettingsContract.THEME_MODE to 2), settings.all)
    }

    @Test fun failedMigrationDoesNotEraseOriginalCredential() = withCredentials { _, settings, directory ->
        val invalidDirectory = directory.resolve("blocked").apply { writeText("not a directory") }
        val storage = DropboxCredentials(settings, File(invalidDirectory, "credential"))
        assertFalse(storage.prepareForBackup())
        assertEquals("old-token", settings.getString("credential", null))
        assertEquals(2, settings.getInt(SettingsContract.THEME_MODE, 0))
    }

    @Test fun disconnectRemovesBothNewAndLegacyCredentials() = withCredentials { storage, settings, _ ->
        assertTrue(storage.save("new-token"))
        storage.clear()
        assertTrue(storage.migrate())
        assertNull(storage.load())
        assertEquals(mapOf(SettingsContract.THEME_MODE to 2), settings.all)
    }

    @Test fun backupRulesRetainSettingsButExcludeLegacyJournal() {
        assertEquals(DropboxBackupAgent::class.java.name, context.applicationInfo.backupAgentName)
        for ((resource, expectedSections) in listOf(
            R.xml.backup_rules to setOf("full-backup-content"),
            R.xml.data_extraction_rules to setOf("cloud-backup", "device-transfer"),
        )) {
            val excludedSections = mutableSetOf<String>()
            var section = ""
            context.resources.getXml(resource).use { parser ->
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG) continue
                    if (parser.name in expectedSections) section = parser.name
                    assertFalse(parser.name == "include")
                    if (parser.name == "exclude" && parser.getAttributeValue(null, "domain") == "sharedpref") {
                        val path = parser.getAttributeValue(null, "path")
                        assertFalse(path == "${SettingsContract.APP_NAME}.xml")
                        if (path == "${SettingsContract.APP_NAME}.xml.bak") excludedSections += section
                    }
                }
            }
            assertEquals(expectedSections, excludedSections)
        }
    }

    private fun withCredentials(test: (DropboxCredentials, SharedPreferences, File) -> Unit) {
        val name = "test-dropbox-${UUID.randomUUID()}"
        val directory = context.noBackupFilesDir.resolve(name)
        val settings = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolatedContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int) = settings
            override fun getNoBackupFilesDir() = directory
        }
        try {
            assertTrue(directory.mkdir())
            assertTrue(settings.edit()
                .putString("credential", "old-token")
                .putString("user-id", "old-account")
                .putInt(SettingsContract.THEME_MODE, 2)
                .commit())
            test(DropboxCredentials(isolatedContext), settings, directory)
        } finally {
            directory.deleteRecursively()
            context.deleteSharedPreferences(name)
        }
    }
}
