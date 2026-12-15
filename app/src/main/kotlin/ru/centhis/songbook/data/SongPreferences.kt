package ru.centhis.songbook.data

import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Numbers stay strings in songPrefs.json. Preserve unknown fields from other clients. */
class SongPreferences private constructor(
    private val file: File,
    private val cache: File,
    private val values: JSONObject?
) {
    fun getInt(key: String, default: Int): Int =
        values?.optString(key)?.toIntOrNull() ?: default

    fun putInt(key: String, value: Int) {
        val snapshot = values?.put(key, value.toString())?.toString() ?: return
        writes.launch { save(file, cache, snapshot) }
    }

    companion object {
        // A confirmed setting must survive navigation. Reads and deletes use the same queue.
        private val writes = CoroutineScope(libraryWrites)

        suspend fun load(item: Item, cache: File): SongPreferences = withContext(libraryWrites) {
            val file = File(item.source, "songPrefs.json")
            val values = try {
                if (file.exists()) JSONObject(file.readText())
                else JSONObject().also { save(file, cache, it.toString()) }
            } catch (e: IOException) {
                Log.e("SongPreferences", "Cannot read settings", e)
                null
            } catch (e: JSONException) {
                Log.e("SongPreferences", "Malformed settings, leaving file untouched", e)
                null
            }
            SongPreferences(file, cache, values)
        }

        private fun save(file: File, cache: File, snapshot: String) {
            try {
                val temp = File.createTempFile("prefs-", ".tmp", cache)
                try {
                    temp.writeText(snapshot)
                    Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } finally {
                    temp.delete()
                }
            } catch (e: IOException) {
                Log.e("SongPreferences", "Cannot save settings", e)
            }
        }
    }
}
