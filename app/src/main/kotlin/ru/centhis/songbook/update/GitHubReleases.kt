// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ru.centhis.songbook.BuildConfig

internal object GitHubReleases {
    private const val LATEST = "https://api.github.com/repos/centhis/Songbook/releases/latest"
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    fun latest(): Release? {
        val request = Request.Builder().url(LATEST)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Songbook/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
            val source = response.body.source()
            if (source.request(1024L * 1024)) throw IOException("Oversized release metadata")
            return parse(source.readUtf8(), BuildConfig.VERSION_NAME)
        }
    }

    fun parse(json: String, current: String): Release? {
        val data = JSONObject(json)
        if (data.getBoolean("draft") || data.getBoolean("prerelease")) return null
        val files = data.getJSONArray("assets")
        val assets = buildList {
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                if (file.optString("state") == "uploaded") {
                    add(Asset(file.getString("name"), file.getLong("size"), file.optString("digest")))
                }
            }
        }
        val notes = if (data.isNull("body")) "" else data.getString("body")
        return findUpdate(current, data.getString("tag_name"), notes, assets)
    }
}
