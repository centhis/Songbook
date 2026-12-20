// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.data.defaultInstrument
import ru.centhis.songbook.util.Instrument

class SettingsLayoutTest {
    @Test fun instrumentDefaultsToGuitarAndPersistsBothChoices() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "instrument-test-${java.util.UUID.randomUUID()}"
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            assertEquals(Instrument.GUITAR, prefs.defaultInstrument)
            for (instrument in listOf(Instrument.UKULELE, Instrument.GUITAR)) {
                prefs.defaultInstrument = instrument
                assertEquals(instrument, context.getSharedPreferences(name, Context.MODE_PRIVATE).defaultInstrument)
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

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
                    if (layout == R.layout.activity_settings) {
                        for (button in listOf(R.id.defaultGuitar, R.id.defaultUkulele)) {
                            val option = view.findViewById<View>(button)
                            assertTrue(option.measuredHeight > 0 && option.measuredWidth > 0)
                        }
                    } else {
                        assertNull(view.findViewById<View>(R.id.defaultInstrument))
                    }
                }
            }
        }
    }
}
