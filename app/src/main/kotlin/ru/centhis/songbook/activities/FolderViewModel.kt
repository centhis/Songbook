// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.centhis.songbook.data.LibraryLocation

/** Keep folder selection across rotations without retaining the settings screen. */
internal class FolderViewModel : ViewModel() {
    private val pending = MutableStateFlow<Deferred<Unit>?>(null)
    val selection = pending.asStateFlow()

    fun select(context: Context, tree: Uri) {
        if (pending.value != null) return
        val app = context.applicationContext
        pending.value = viewModelScope.async { LibraryLocation.select(app, tree) }
    }

    fun consumed() {
        pending.value = null
    }
}
