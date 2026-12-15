package ru.centhis.songbook.dropbox

import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2

internal object DropboxClientFactory {
    private var client: DbxClientV2? = null

    fun init(credential: DbxCredential) {
        val refreshedCredential = DbxCredential(
            credential.accessToken,
            -1L,
            credential.refreshToken,
            credential.appKey,
        )
        if (client == null) {
            client = DbxClientV2(DbxRequestConfigFactory.getRequestConfig(), refreshedCredential)
        }
    }

    fun getClient(): DbxClientV2 = checkNotNull(client) { "Client not initialized" }
}
