// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R

internal sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val percent: Int) : DownloadState
    data class Ready(val file: File) : DownloadState
    data class Failed(val message: Int) : DownloadState
}

internal class UpdateDownload(application: Application) : AndroidViewModel(application) {
    private val apk = UpdateApk(application)
    private val mutableState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state = mutableState.asStateFlow()

    fun start(release: Release) {
        if (state.value is DownloadState.Downloading || state.value is DownloadState.Ready) return
        mutableState.value = DownloadState.Downloading(0)
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    apk.prepare(release) { mutableState.value = DownloadState.Downloading(it) }
                }
                mutableState.value = DownloadState.Ready(file)
            } catch (error: CancellationException) {
                throw error
            } catch (_: InvalidApk) {
                fail(R.string.update_invalid)
            } catch (_: Exception) {
                fail(R.string.update_failed)
            }
        }
    }

    fun fail(message: Int) {
        mutableState.value = DownloadState.Failed(message)
    }

    fun consume(ready: DownloadState.Ready) = mutableState.compareAndSet(ready, DownloadState.Idle)
}
