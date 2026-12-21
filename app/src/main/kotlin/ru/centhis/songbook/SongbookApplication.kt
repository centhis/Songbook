// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.update.GitHubReleases
import ru.centhis.songbook.update.Release
import ru.centhis.songbook.update.UpdateApk

open class SongbookApplication : Application() {
    private val availableRelease = MutableStateFlow<Release?>(null)
    internal val update = availableRelease.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(
            prefs.getInt(SettingsContract.THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        )
        if (BuildConfig.BUILD_TYPE == "release") {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                checkForUpdate {
                    UpdateApk(this@SongbookApplication).clean()
                    GitHubReleases.latest()
                }
            }
        }
    }

    internal fun checkForUpdate(fetch: () -> Release?) {
        // Checking is optional. A missing release or an offline start must not interrupt the catalog.
        availableRelease.value = try {
            fetch()
        } catch (_: Exception) {
            null
        }
    }
}
