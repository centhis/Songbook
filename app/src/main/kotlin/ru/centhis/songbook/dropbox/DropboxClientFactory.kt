// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2

internal object DropboxClientFactory {
    @Volatile
    private var client: DbxClientV2? = null

    fun init(credential: DbxCredential) {
        client = DbxClientV2(DbxRequestConfigFactory.getRequestConfig(), credential)
    }

    fun hasClient(): Boolean = client != null

    fun getClient(): DbxClientV2 = checkNotNull(client) { "Client not initialized" }

    fun clear() {
        client = null
    }
}
