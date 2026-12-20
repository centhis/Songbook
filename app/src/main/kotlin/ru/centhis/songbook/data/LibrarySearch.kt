// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

private val songTextFiles = setOf(SettingsContract.GUITAR_TEXT_FILE, SettingsContract.UKULELE_TEXT_FILE)
internal const val SEARCH_BATCH_SIZE = 16

internal data class SearchBatch(val songs: List<SearchEntry>, val incomplete: Boolean)

// Traverse the selected tree using the provider's listed entries, never resolving each
// file again from its path. A damaged song must not hide the rest of the library.
internal fun SongLibrary.searchBatches(): Flow<SearchBatch> = channelFlow {
    for (artist in songs.children().filter { it.isDirectory }) {
        launch {
            var incomplete = false
            fun <T> read(block: () -> T): T? = try {
                ensureActive()
                block()
            } catch (_: IOException) {
                incomplete = true
                null
            }

            val entries = mutableListOf<SearchEntry>()
            for (track in read { artist.children() }.orEmpty()) {
                if (!track.isDirectory) continue
                val files = read { track.children() } ?: continue
                val versions = files.mapNotNull { file ->
                    if (file.isFile && file.name in songTextFiles) read { file.readText() } else null
                }
                if (versions.isEmpty()) continue
                entries += SearchEntry(artist.name, Item(track.name, track.path, "folder"), versions)
                if (entries.size == SEARCH_BATCH_SIZE) {
                    send(SearchBatch(entries.toList(), incomplete))
                    entries.clear()
                }
            }
            if (entries.isNotEmpty() || incomplete) send(SearchBatch(entries, incomplete))
        }
    }
}.flowOn(Dispatchers.IO.limitedParallelism(4))
