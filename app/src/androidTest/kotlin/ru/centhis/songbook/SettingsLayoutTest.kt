// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLayoutTest {
    @Test fun bothSettingsScreensMeasureInEachTheme() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val base = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { uiMode = night }
                )
                val context = ContextThemeWrapper(base, R.style.Theme_Songbook)
                val width = (360 * context.resources.displayMetrics.density).toInt()
                for ((layout, toggle) in listOf(
                    R.layout.activity_settings to R.id.defaultShowChordSwitch,
                    R.layout.activity_settings_song to R.id.showChordSwitch,
                )) {
                    val view = LayoutInflater.from(context).inflate(layout, FrameLayout(context), false)
                    view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
                    assertTrue(view.findViewById<View>(toggle).measuredHeight > 0)
                }
            }
        }
    }
}
