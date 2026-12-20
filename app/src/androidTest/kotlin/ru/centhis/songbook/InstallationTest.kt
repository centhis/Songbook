// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallationTest {
    @Test fun targetsIsolatedPackage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("ru.centhis.songbook.debug", context.packageName)
        assertEquals(31, context.applicationInfo.minSdkVersion)
    }
}
