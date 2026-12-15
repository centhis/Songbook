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
        val serializedCredential = prefs.getString(CREDENTIAL, null)
        val credential = if (serializedCredential == null) {
            Auth.getDbxCredential()?.also {
                prefs.edit().putString(CREDENTIAL, it.toString()).apply()
            }
        } else {
            try {
                DbxCredential.Reader.readFully(serializedCredential)
            } catch (error: JsonReadException) {
                throw IllegalStateException("Credential data corrupted: ${error.message}")
            }
        }

        if (credential != null) {
            DropboxClientFactory.init(credential)
            loadData()
        }
        val uid = Auth.getUid()
        if (uid != null && uid != prefs.getString("user-id", null)) {
            prefs.edit().putString("user-id", uid).apply()
        }
    }

    protected abstract fun loadData()

    protected fun hasToken(): Boolean =
        getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
            .getString(CREDENTIAL, null) != null

    companion object {
        private const val CREDENTIAL = "credential"

        fun startOAuth2Authentication(context: Context, appKey: String, scope: List<String>?) {
            Auth.startOAuth2PKCE(context, appKey, DbxRequestConfigFactory.getRequestConfig(), scope = scope)
        }
    }
}
