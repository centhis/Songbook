// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.app.Activity
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import ru.centhis.songbook.activities.MainActivity
import ru.centhis.songbook.data.LibraryLocation

class ScreenInsetsTest {
    @Test fun catalogSearchAndListStayBetweenBarsInEdgeToEdgeMode() {
        assumeNotNull(LibraryLocation.selected(InstrumentationRegistry.getInstrumentation().targetContext))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val drawn = CountDownLatch(1)
            scenario.onActivity { activity ->
                // Exercise the same window mode on devices predating enforced edge-to-edge.
                WindowCompat.setDecorFitsSystemWindows(activity.window, false)
                activity.window.decorView.apply {
                    doOnPreDraw { drawn.countDown() }
                    requestApplyInsets()
                    requestLayout()
                }
            }
            assertTrue("Window did not relayout", drawn.await(5, TimeUnit.SECONDS))
            scenario.onActivity { it.assertBetweenBars(R.id.mainSearchET, R.id.list) }
        }
    }
}

internal fun Activity.assertBetweenBars(first: Int, last: Int) {
    fun View.windowTop() = IntArray(2).also { getLocationInWindow(it) }[1]
    val decor = window.decorView
    val bars = WindowInsetsCompat.toWindowInsetsCompat(decor.rootWindowInsets, decor)
        .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val toolbar = requireViewById<View>(androidx.appcompat.R.id.action_bar)
    val top = requireViewById<View>(first)
    val bottom = requireViewById<View>(last)
    val headerEnd = toolbar.windowTop() + toolbar.height
    val contentEnd = bottom.windowTop() + bottom.height
    assertTrue(toolbar.isShown && toolbar.height > 0 && top.isShown && top.height > 0)
    assertTrue("Controls start at ${top.windowTop()}, header ends at $headerEnd",
        top.windowTop() >= maxOf(headerEnd, bars.top))
    assertTrue(bottom.isShown && bottom.height > 0)
    assertTrue("Content ends at $contentEnd, navigation starts at ${decor.height - bars.bottom}",
        contentEnd <= decor.height - bars.bottom)
}
