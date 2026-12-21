// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import ru.centhis.songbook.data.SettingsContract

internal class DropboxCredentials(
    private val settings: SharedPreferences,
    file: File,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(SettingsContract.APP_NAME, Context.MODE_PRIVATE),
        context.noBackupFilesDir.resolve("dropbox-credential"),
    )

    private val auth = AtomicFile(file)

    fun migrate(): Boolean {
        if (!settings.contains(CREDENTIAL) && !settings.contains(LEGACY_USER_ID)) return true
        return prepareForBackup()
    }

    fun prepareForBackup(): Boolean {
        val legacy = settings.all[CREDENTIAL] as? String
        // Keep the old copy until the new one has been written to disk.
        try {
            if (legacy != null && load() == null && !save(legacy)) return false
        } catch (_: IOException) {
            return false
        }
        return removeLegacy()
    }

    // A restore may deliver a settings file created before Dropbox had separate preferences.
    fun removeLegacy(): Boolean = settings.edit().remove(CREDENTIAL).remove(LEGACY_USER_ID).commit()

    @Throws(IOException::class)
    fun load(): String? = try {
        auth.readFully().decodeToString()
    } catch (failure: FileNotFoundException) {
        if (auth.baseFile.exists()) throw failure
        null
    }

    fun save(credential: String): Boolean = try {
        val stream = auth.startWrite()
        try {
            stream.write(credential.encodeToByteArray())
            auth.finishWrite(stream)
        } catch (failure: IOException) {
            auth.failWrite(stream)
            throw failure
        }
        load() == credential
    } catch (_: IOException) {
        false
    }

    fun clear() {
        removeLegacy()
        auth.delete()
    }

    companion object {
        private const val CREDENTIAL = "credential"
        private const val LEGACY_USER_ID = "user-id"
    }
}
