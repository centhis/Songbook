// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val apk = Asset("songbook-release.apk", 123, "sha256:" + "01".repeat(32))

    private fun newer(tag: String, vararg files: Asset, current: String = "1.5.9") =
        findUpdate(current, tag, "Текст выпуска", files.toList())

    @Test fun comparesReleaseNumbersNumerically() {
        assertEquals("1.5.10", newer("v1.5.10", apk)?.version)
        assertNotNull(newer("v1.6.0", apk))
        assertNotNull(newer("v2.0.0", apk))
        assertNull(newer("v1.5.9", apk))
        assertNull(newer("v1.5.8", apk))
        assertNull(newer("v1.4.99", apk))
    }

    @Test fun ignoresTestVersionsAndInvalidTags() {
        for (tag in listOf("v2.0.0-rc1", "v2.0", "v2.0.0/other", "v999999999999.0.0", "v2.0.0?x")) {
            assertNull(newer(tag, apk))
        }
    }

    @Test fun requiresOneRecognizedReleaseApkAndIgnoresSourceArchives() {
        val tag = "v1.6.0"
        val archive = apk.copy(name = "sources.zip")
        val versioned = apk.copy(name = "Songbook-1.6.0.apk")
        assertNull(newer(tag, archive))
        assertNull(newer(tag, apk, versioned))
        assertNull(newer(tag, apk.copy(name = "app-debug.apk")))
        assertNull(newer(tag, apk.copy(name = "app-release-unsigned.apk")))
        assertNull(newer(tag, apk.copy(name = "Songbook-1.5.0.apk")))
        assertNull(newer(tag, apk.copy(name = "../file.apk")))
        assertNull(newer(tag, apk.copy(size = 0)))
        assertNull(newer(tag, apk.copy(digest = "sha256:invalid")))
        val update = requireNotNull(newer(tag, archive, versioned))
        assertEquals("https://github.com/centhis/Songbook/releases/download/v1.6.0/Songbook-1.6.0.apk", update.url)
        assertEquals("Текст выпуска", update.notes)
    }
}
