// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.dropbox.core.android.Auth
import com.dropbox.core.json.JsonReadException
import com.dropbox.core.oauth.DbxCredential
import ru.centhis.songbook.data.SettingsContract

abstract class DropboxActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
        if (awaitingOAuth) {
            awaitingOAuth = false
            Auth.getDbxCredential()?.let { credential ->
                prefs.edit().putString(CREDENTIAL, credential.toString()).apply()
                DropboxClientFactory.init(credential)
                return
            }
        }
        if (!DropboxClientFactory.hasClient()) {
            try {
                val serialized = prefs.getString(CREDENTIAL, null) ?: return
                DropboxClientFactory.init(DbxCredential.Reader.readFully(serialized))
            } catch (_: JsonReadException) {
                forgetDropbox()
            } catch (_: IllegalArgumentException) {
                forgetDropbox()
            } catch (_: ClassCastException) {
                forgetDropbox()
            }
        }
    }

    protected fun hasToken(): Boolean = DropboxClientFactory.hasClient()

    protected fun forgetDropbox() {
        DropboxClientFactory.clear()
        getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
            .edit().remove(CREDENTIAL).remove("user-id").apply()
    }

    companion object {
        private const val CREDENTIAL = "credential"
        private var awaitingOAuth = false

        fun startOAuth2Authentication(context: Context, appKey: String, scope: List<String>?) {
            Auth.startOAuth2PKCE(context, appKey, DbxRequestConfigFactory.getRequestConfig(), scope = scope)
            awaitingOAuth = true
        }
    }
}
