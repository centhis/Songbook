package ru.centhis.songbook

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import ru.centhis.songbook.data.SettingsContract

open class SongbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(
            prefs.getInt(SettingsContract.THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        )
    }
}
