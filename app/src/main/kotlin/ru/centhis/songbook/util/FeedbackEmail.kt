package ru.centhis.songbook.util

import android.app.Activity
import android.content.Intent
import ru.centhis.songbook.data.SettingsContract

fun sendSongError(activity: Activity, message: String) {
    activity.startActivity(Intent(Intent.ACTION_SEND).apply {
        type = "plain/text"
        putExtra(Intent.EXTRA_EMAIL, arrayOf(SettingsContract.LOG_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "Songbook error")
        putExtra(Intent.EXTRA_TEXT, message)
    })
}
