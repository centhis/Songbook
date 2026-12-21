// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.toByteString

class UpdateFileProvider : FileProvider()

internal class InvalidApk : IOException("Unexpected update APK")

@Suppress("DEPRECATION")
internal fun installIntent(context: Context, file: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Only grant the file to a system APK handler, never to a store or profile forwarder.
    val flags = PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY
    val handlers = if (Build.VERSION.SDK_INT >= 33) {
        context.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
    } else {
        context.packageManager.queryIntentActivities(intent, flags)
    }
    val installer = handlers.firstOrNull { it.match > 0 && it.activityInfo.exported }?.activityInfo
        ?: throw ActivityNotFoundException()
    return intent.setClassName(installer.packageName, installer.name)
}

internal class UpdateApk(private val context: Context) {
    private val folder get() = context.cacheDir.resolve("updates")

    fun clean() {
        folder.listFiles()?.forEach { it.delete() }
    }

    suspend fun prepare(release: Release, progress: (Int) -> Unit): File {
        folder.mkdirs()
        val target = folder.resolve("${release.sha256}.apk")
        try {
            if (!target.exists()) {
                val partial = File.createTempFile("update-", ".part", folder)
                try {
                    val request = Request.Builder().url(release.url).build()
                    client.newCall(request).execute().use { response ->
                        if (response.code != 200) throw IOException("Download HTTP ${response.code}")
                        val body = response.body
                        if (body.contentLength() >= 0 && body.contentLength() != release.size) throw InvalidApk()
                        copyApk(body.byteStream(), partial, release, progress)
                    }
                    if (!partial.renameTo(target)) throw IOException("Could not save APK")
                } finally {
                    partial.delete()
                }
            } else {
                target.inputStream().use { copyApk(it, null, release, progress) }
            }
            verifyArchive(context, target, release.version)
            return target
        } catch (error: InvalidApk) {
            target.delete()
            throw error
        }
    }

    private companion object {
        val client by lazy {
            OkHttpClient.Builder()
                .followSslRedirects(false)
                .readTimeout(30, TimeUnit.SECONDS)
                .addNetworkInterceptor { chain ->
                    val url = chain.request().url
                    if (!url.isHttps || url.port != 443 || url.host !in setOf(
                            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
                        )) throw IOException("Unexpected release host")
                    chain.proceed(chain.request())
                }
                .build()
        }
    }
}

internal suspend fun copyApk(source: InputStream, destination: File?, release: Release, progress: (Int) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    val buffer = ByteArray(64 * 1024)
    destination?.outputStream().use { output ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = source.read(buffer)
            if (count < 0) break
            total += count
            if (total > release.size) throw InvalidApk()
            digest.update(buffer, 0, count)
            output?.write(buffer, 0, count)
            progress((100 * total / release.size).toInt())
        }
    }
    if (total != release.size || digest.digest().toByteString().hex() != release.sha256) throw InvalidApk()
}

@Suppress("DEPRECATION")
internal fun verifyArchive(context: Context, file: File, version: String) {
    val manager = context.packageManager
    val installed: PackageInfo
    val candidate: PackageInfo?
    if (Build.VERSION.SDK_INT >= 33) {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        installed = manager.getPackageInfo(context.packageName, flags)
        candidate = manager.getPackageArchiveInfo(file.path, flags)
    } else {
        installed = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        candidate = manager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
    }
    requireUpgrade(installed, candidate, version)
}

internal fun requireUpgrade(installed: PackageInfo, candidate: PackageInfo?, version: String) {
    val signer = installed.signingInfo?.apkContentsSigners?.singleOrNull() ?: throw InvalidApk()
    if (candidate == null || candidate.packageName != installed.packageName ||
        candidate.versionName != version || candidate.longVersionCode <= installed.longVersionCode ||
        candidate.signingInfo?.apkContentsSigners?.singleOrNull() != signer ||
        (candidate.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) > Build.VERSION.SDK_INT
    ) throw InvalidApk()
}
