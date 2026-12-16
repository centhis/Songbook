package ru.centhis.songbook.catalog

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SongLibrary

class CatalogViewModel(
    private val library: SongLibrary,
    private val artist: Item?
) : ViewModel() {
    private val items = MutableStateFlow<List<Item>>(emptyList())
    private val query = MutableStateFlow("")
    val unavailable = MutableStateFlow(false)
    private var loading: Job? = null

    val results = combine(items, query) { entries, filter ->
        if (filter.isEmpty()) entries else entries.filter { it.name.contains(filter, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun search(text: String) {
        query.value = text
    }

    fun refresh() {
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                items.value = if (artist == null) library.artists() else library.tracks(artist)
                unavailable.value = false
            } catch (e: IOException) {
                items.value = emptyList()
                unavailable.value = true
                android.util.Log.e("Catalog", "Cannot read library", e)
            }
        }
    }

    suspend fun delete(item: Item, prefs: SharedPreferences): Boolean = library.delete(item, prefs)
}
