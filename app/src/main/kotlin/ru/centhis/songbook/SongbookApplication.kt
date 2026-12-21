// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.update.GitHubReleases
import ru.centhis.songbook.update.UpdateApk
import ru.centhis.songbook.update.UpdateChecker

open class SongbookApplication : Application() {
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val updates = UpdateChecker()

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(
            prefs.getInt(SettingsContract.THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        )
        refreshUpdates(startup = true)
    }

    internal fun refreshUpdates(startup: Boolean = false) {
        if (BuildConfig.BUILD_TYPE != "release") return
        background.launch {
            updates.check {
                if (startup) UpdateApk(this@SongbookApplication).clean()
                GitHubReleases.latest()
            }
        }
    }
}
