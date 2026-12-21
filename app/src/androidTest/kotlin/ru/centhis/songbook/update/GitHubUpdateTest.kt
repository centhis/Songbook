// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.net.UnknownHostException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import ru.centhis.songbook.R
import ru.centhis.songbook.SongbookApplication
import ru.centhis.songbook.activities.AboutDialog
import ru.centhis.songbook.activities.MainActivity
import ru.centhis.songbook.data.LibraryLocation

class GitHubUpdateTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as SongbookApplication
    private val metadata = """
        {"draft":false,"prerelease":false,"tag_name":"v1.5.1","body":"Улучшен поиск",
         "assets":[{"name":"songbook-release.apk","size":219673102,"state":"uploaded",
         "digest":"sha256:${"ab".repeat(32)}","browser_download_url":"https://example.org/other.apk"}]}
    """.trimIndent()

    @Test fun usesOnlyStableUploadedAssetsFromSongbook() {
        val data = JSONObject(metadata)
        val release = requireNotNull(GitHubReleases.parse(metadata, "1.5.0"))
        assertEquals("https://github.com/centhis/Songbook/releases/download/v1.5.1/songbook-release.apk", release.url)
        assertEquals("Улучшен поиск", release.notes)
        for (flag in listOf("draft", "prerelease")) {
            assertNull(GitHubReleases.parse(JSONObject(metadata).put(flag, true).toString(), "1.5.0"))
        }
        data.getJSONArray("assets").getJSONObject(0).put("state", "starter")
        assertNull(GitHubReleases.parse(data.toString(), "1.5.0"))
        app.updates.check { throw IOException("offline") }
        assertNull(app.updates.state.value.release)
        app.updates.check { GitHubReleases.parse("{}", "1.5.0") }
        assertNull(app.updates.state.value.release)
    }

    @Suppress("DEPRECATION")
    @Test fun checksActualApkSignerPackageAndBothVersions() {
        val manager = app.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = manager.getPackageInfo(app.packageName, flags)
        val same = requireNotNull(manager.getPackageArchiveInfo(app.applicationInfo.sourceDir, flags))
        val version = requireNotNull(same.versionName)
        assertThrows(InvalidApk::class.java) { requireUpgrade(installed, same, version) }
        installed.longVersionCode = same.longVersionCode - 1
        requireUpgrade(installed, same, version)
        assertThrows(InvalidApk::class.java) { requireUpgrade(installed, same, "0.0.0") }
        same.packageName = "org.example.other"
        assertThrows(InvalidApk::class.java) { requireUpgrade(installed, same, version) }
        same.packageName = app.packageName
        same.signingInfo = manager.getPackageInfo("android", flags).signingInfo
        assertThrows(InvalidApk::class.java) { requireUpgrade(installed, same, version) }
    }

    // AppCompat posts menu invalidation for the next frame, after the main queue can go idle.
    private fun ActivityScenario<MainActivity>.awaitBadge(visible: Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var shown = false
            onActivity { shown = it.findViewById<View>(R.id.action_update)?.isShown == true }
            if (shown == visible) return
            SystemClock.sleep(32)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for update badge visibility = $visible")
    }

    @Test fun lateResponseShowsBadgeAndOpensAboutWithoutStartingInstallation() {
        assumeNotNull(LibraryLocation.selected(app))
        app.updates.check { null }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertNull(activity.findViewById<View>(R.id.action_update))
                    app.updates.check { GitHubReleases.parse(metadata, "1.5.0") }
                }
                scenario.awaitBadge(true)
                scenario.onActivity { activity ->
                    val badge = activity.findViewById<View>(R.id.action_update)
                    assertTrue(requireNotNull(badge).isShown)
                    assertTrue(badge.performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val about = activity.supportFragmentManager.findFragmentByTag("about") as AboutDialog
                    val dialog = about.requireDialog()
                    assertTrue(dialog.requireViewById<View>(R.id.updateCard).isShown)
                    assertTrue(dialog.requireViewById<TextView>(R.id.updateTitle).text.contains("1.5.1"))
                    assertEquals("Улучшен поиск", dialog.requireViewById<TextView>(R.id.releaseNotes).text)
                    assertTrue(dialog.requireViewById<View>(R.id.updateButton).isShown)
                    app.updates.check { throw UnknownHostException() }
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val dialog = (activity.supportFragmentManager.findFragmentByTag("about") as AboutDialog).requireDialog()
                    assertEquals(activity.getString(R.string.update_offline), dialog.requireViewById<TextView>(R.id.checkResult).text)
                    assertTrue(dialog.requireViewById<View>(R.id.updateButton).isEnabled)
                    assertTrue(activity.requireViewById<View>(R.id.action_update).isShown)
                    app.updates.check { null }
                }
                scenario.awaitBadge(false)
                scenario.onActivity { activity ->
                    val about = activity.supportFragmentManager.findFragmentByTag("about") as AboutDialog
                    assertFalse(about.requireDialog().requireViewById<View>(R.id.updateCard).isShown)
                    val result = about.requireDialog().requireViewById<TextView>(R.id.checkResult)
                    assertTrue(result.isShown)
                    assertEquals(activity.getString(R.string.update_none), result.text)
                    assertNull(activity.findViewById<View>(R.id.action_update))
                }
            }
        } finally {
            app.updates.check { null }
        }
    }
}
