// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.drive

import android.content.Context
import android.content.SharedPreferences
import ru.centhis.songbook.data.SettingsContract

/** Remember the user's choice, never an OAuth token. */
internal class DriveAccount(val id: String, val email: String) {
    init {
        require(id.isNotBlank() && email.isNotBlank())
    }

    fun save(prefs: SharedPreferences) {
        prefs.edit().putString(ID, id).putString(EMAIL, email).apply()
    }

    companion object {
        private const val ID = "drivePermissionId"
        private const val EMAIL = "driveAccountEmail"

        fun load(prefs: SharedPreferences): DriveAccount? {
            val id = prefs.getString(ID, null) ?: return null
            val email = prefs.getString(EMAIL, null) ?: return null
            return DriveAccount(id, email)
        }

        fun preferences(context: Context): SharedPreferences =
            context.getSharedPreferences(SettingsContract.APP_NAME, Context.MODE_PRIVATE)
    }
}
