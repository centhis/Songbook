package ru.centhis.songbook.dropbox

import android.util.Log
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.http.OkHttp3Requestor

internal object DbxRequestConfigFactory {
    private val config by lazy {
        DbxRequestConfig.newBuilder("CenthisSongBook")
            .withHttpRequestor(OkHttp3Requestor(OkHttp3Requestor.defaultOkHttpClient()))
            .build()
    }

    fun getRequestConfig(): DbxRequestConfig {
        Log.d("SB-file", "DbxRequestConfigFactory DbxRequestConfig start")
        val requestConfig = config
        Log.d("SB-file", "DbxRequestConfigFactory DbxRequestConfig end")
        return requestConfig
    }
}
