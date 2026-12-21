// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.dropbox.core.android.Auth
import com.dropbox.core.json.JsonReadException
import com.dropbox.core.oauth.DbxCredential
import java.io.IOException
import ru.centhis.songbook.R

abstract class DropboxActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        if (!awaitingOAuth && DropboxClientFactory.hasClient()) return
        val credentials = DropboxCredentials(this)
        credentials.migrate()
        if (awaitingOAuth) {
            awaitingOAuth = false
            Auth.getDbxCredential()?.let { credential ->
                if (!credentials.save(credential.toString())) {
                    Toast.makeText(this, R.string.dropbox_save_failed, Toast.LENGTH_LONG).show()
                }
                DropboxClientFactory.init(credential)
                return
            }
        }
        if (!DropboxClientFactory.hasClient()) {
            try {
                val serialized = credentials.load() ?: return
                DropboxClientFactory.init(DbxCredential.Reader.readFully(serialized))
            } catch (_: JsonReadException) {
                forgetDropbox()
            } catch (_: IllegalArgumentException) {
                forgetDropbox()
            } catch (_: ClassCastException) {
                forgetDropbox()
            } catch (_: IOException) {
                // Leave the saved credential available for another attempt.
            }
        }
    }

    protected fun hasToken(): Boolean = DropboxClientFactory.hasClient()

    protected fun forgetDropbox() {
        DropboxClientFactory.clear()
        DropboxCredentials(this).clear()
    }

    companion object {
        private var awaitingOAuth = false

        fun startOAuth2Authentication(context: Context, appKey: String, scope: List<String>?) {
            Auth.startOAuth2PKCE(context, appKey, DbxRequestConfigFactory.getRequestConfig(), scope = scope)
            awaitingOAuth = true
        }
    }
}
