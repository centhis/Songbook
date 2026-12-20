// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.res.Configuration
import androidx.core.graphics.ColorUtils
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test fun lightPalette() = checkPalette(Configuration.UI_MODE_NIGHT_NO)

    @Test fun darkPalette() = checkPalette(Configuration.UI_MODE_NIGHT_YES)

    private fun checkPalette(mode: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
            .createConfigurationContext(Configuration().apply { uiMode = mode })

        fun readable(foreground: Int, background: Int) {
            val ratio = ColorUtils.calculateContrast(context.getColor(foreground), context.getColor(background))
            assertTrue("${context.resources.getResourceEntryName(foreground)} contrast $ratio", ratio >= 4.5)
        }

        readable(R.color.sb_text, R.color.sb_bg)
        readable(R.color.sb_accent, R.color.sb_bg)
        readable(R.color.sb_on_accent, R.color.sb_accent)
        readable(R.color.sb_muted, R.color.sb_surface)
        readable(R.color.sb_muted, R.color.sb_control)
        readable(R.color.sb_accent, R.color.sb_tint)
    }
}
