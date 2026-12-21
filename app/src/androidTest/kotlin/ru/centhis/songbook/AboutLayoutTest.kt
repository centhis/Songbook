// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.databinding.DialogAboutBinding

class AboutLayoutTest {
    @Test fun aboutShowsCountAndBothActionsInEachTheme() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val base = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { uiMode = night }
                )
                val context = ContextThemeWrapper(base, R.style.Theme_Songbook)
                val density = context.resources.displayMetrics.density
                val binding = DialogAboutBinding.inflate(LayoutInflater.from(context))
                with(binding) {
                    version.text = context.getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                    songCount.text = "1 234"
                    checkUpdates.visibility = View.VISIBLE
                    checkResult.visibility = View.VISIBLE
                    checkResult.setText(R.string.update_offline)
                    root.measure(
                        MeasureSpec.makeMeasureSpec((300 * density).toInt(), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec((420 * density).toInt(), MeasureSpec.AT_MOST)
                    )
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    assertTrue(checkUpdates.height >= 48 * density && checkUpdates.bottom <= checkResult.top)
                    assertTrue(checkResult.lineCount > 0)
                    assertTrue(countLabel.width > 0 && countLabel.right <= songCount.left)
                    assertTrue(songCount.lineCount == 1)
                    assertTrue(repository.width > 0 && repository.right <= close.left)
                    assertTrue(close.width > 0 && close.right <= (root.width - root.paddingLeft - root.paddingRight))
                }
            }
        }
    }
}
