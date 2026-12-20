// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.util.Log
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Numbers stay strings in songPrefs.json. Preserve unknown fields from other clients. */
class SongPreferences private constructor(
    private val file: LibraryFile,
    private val values: JSONObject?
) {
    fun getInt(key: String, default: Int): Int =
        values?.optString(key)?.toIntOrNull() ?: default

    fun getString(key: String): String? = values?.optString(key)?.takeIf(String::isNotEmpty)

    fun putInt(key: String, value: Int) = putString(key, value.toString())

    fun putString(key: String, value: String) {
        val snapshot = values?.put(key, value)?.toString() ?: return
        writes.launch { save(file, snapshot) }
    }

    companion object {
        // A confirmed setting must survive navigation. Reads and deletes use the same queue.
        private val writes = CoroutineScope(libraryWrites)

        suspend fun load(directory: LibraryFile): SongPreferences = withContext(libraryWrites) {
            val file = directory.resolve("songPrefs.json")
            val values = try {
                if (file.exists()) JSONObject(file.readText())
                else JSONObject().also { save(file, it.toString()) }
            } catch (e: IOException) {
                Log.e("SongPreferences", "Cannot read settings", e)
                null
            } catch (e: JSONException) {
                Log.e("SongPreferences", "Malformed settings, leaving file untouched", e)
                null
            }
            SongPreferences(file, values)
        }

        private fun save(file: LibraryFile, snapshot: String) {
            try {
                if (file.parentFile?.isDirectory == true) file.writeText(snapshot)
            } catch (e: IOException) {
                Log.e("SongPreferences", "Cannot save settings", e)
            }
        }
    }
}
