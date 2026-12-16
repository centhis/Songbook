package ru.centhis.songbook

import android.content.Intent
import android.graphics.Rect
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Assume.assumeNotNull
import ru.centhis.songbook.data.LibraryLocation
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.activities.TextSongActivity
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SongLibrary

class ReaderLayoutTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val artist by lazy { SongLibrary.from(context).songs.resolve("ReaderTest-${UUID.randomUUID()}") }

    @Before fun requireTree() = assumeNotNull(LibraryLocation.selected(context))

    @After fun cleanUp() {
        if (LibraryLocation.selected(context) != null && artist.isDirectory) artist.delete()
    }

    @Test fun lyricsHaveVisibleBoundsAfterFirstLayout() {
        val directory = artist.resolve("preview")
        directory.mkdirs()
        directory.resolve("text.txt").writeText("Am\nСтрока\n")
        val intent = Intent(context, TextSongActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("item", Item("preview", directory.path, "folder"))
        val activity = instrumentation.startActivitySync(intent)
        val drawn = CountDownLatch(1)
        try {
            instrumentation.runOnMainSync {
                val rows = activity.findViewById<LinearLayout>(R.id.textSongLayout)
                rows.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val lyric = rows.getChildAt(1) as? TextView
                        if (lyric?.text == "Строка" && lyric.getGlobalVisibleRect(Rect())) {
                            rows.viewTreeObserver.removeOnPreDrawListener(this)
                            drawn.countDown()
                        }
                        return true
                    }
                })
                rows.invalidate()
            }
            assertTrue("Lyrics were not displayed", drawn.await(5, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
