// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.centhis.songbook.data.LibraryQuery
import ru.centhis.songbook.data.SEARCH_BATCH_SIZE
import ru.centhis.songbook.data.SearchEntry
import ru.centhis.songbook.data.SongHit
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.searchBatches

internal class LibrarySearchViewModel(private val library: SongLibrary) : ViewModel() {
    private data class Index(
        val songs: List<SearchEntry> = emptyList(),
        val loading: Boolean = true,
        val incomplete: Boolean = false,
        val failed: Boolean = false,
    )

    data class Results(
        val query: String,
        val matches: List<SongHit>,
        val loading: Boolean,
        val incomplete: Boolean,
        val failed: Boolean,
    )

    private val index = MutableStateFlow(Index())
    private val query = MutableStateFlow("")
    private var scan: Job? = null

    val results = combine(index, query) { snapshot, input ->
        Results(input, LibraryQuery(input).find(snapshot.songs), snapshot.loading, snapshot.incomplete, snapshot.failed)
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), Results("", emptyList(), true, false, false)
    )

    init { refresh() }

    fun search(input: String) {
        query.value = input.trim()
    }

    fun refresh() {
        scan?.cancel()
        // Keep the current list and its scroll position while checking for external edits.
        val firstScan = index.value.songs.isEmpty()
        index.value = index.value.copy(loading = true, failed = false, incomplete = false)
        scan = viewModelScope.launch {
            val songs = mutableListOf<SearchEntry>()
            var incomplete = false
            try {
                library.searchBatches().collect { batch ->
                    songs += batch.songs
                    incomplete = incomplete || batch.incomplete
                    if (firstScan && (index.value.songs.isEmpty() || songs.size - index.value.songs.size >= SEARCH_BATCH_SIZE)) {
                        index.value = Index(songs.toList(), incomplete = incomplete)
                    }
                }
                index.value = Index(songs, loading = false, incomplete = incomplete)
            } catch (_: IOException) {
                index.value = Index(loading = false, failed = true)
            }
        }
    }
}
