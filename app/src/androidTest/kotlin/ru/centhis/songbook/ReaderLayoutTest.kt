// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.Intent
import android.graphics.Rect
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.widget.ScrollView
import ru.centhis.songbook.reader.LyricHighlight
import ru.centhis.songbook.reader.SongLayout
import ru.centhis.songbook.reader.songLyrics
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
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

    @Test fun highlightDoesNotMoveViewportAndRecognitionFollowsManualScroll() {
        val directory = artist.resolve("follow")
        directory.mkdirs()
        val lines = List(80) { if (it % 2 == 0) "Am" else "Свет луны" }
        directory.resolve("text.txt").writeText(lines.joinToString("\n"))
        val activity = instrumentation.startActivitySync(
            Intent(context, TextSongActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("item", Item("follow", directory.path, "folder")),
        )
        val checked = CountDownLatch(1)
        try {
            instrumentation.runOnMainSync {
                val rows = activity.findViewById<LinearLayout>(R.id.textSongLayout)
                val scroll = activity.findViewById<ScrollView>(R.id.textScrollView)
                val highlight = LyricHighlight(scroll, rows)
                var started = false
                rows.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (rows.childCount != lines.size) return true
                        val lyric = rows.getChildAt(41) as TextView
                        if (!started) {
                            started = true
                            highlight.bind(SongLayout.rows(lines, 80, 0), songLyrics(lines))
                            check(0 in highlight.visibleWords() && 41 !in highlight.visibleWords())
                            scroll.scrollTo(0, lyric.top - scroll.height / 4)
                            check(0 !in highlight.visibleWords() && 41 in highlight.visibleWords())
                            highlight.show(songLyrics(lines)[41])
                        } else if (scroll.scrollY == lyric.top - scroll.height / 4) {
                            rows.viewTreeObserver.removeOnPreDrawListener(this)
                            val text = lyric.text as? Spanned ?: return true
                            val span = text.getSpans(0, text.length, BackgroundColorSpan::class.java).singleOrNull()
                                ?: return true
                            val marked = text.subSequence(text.getSpanStart(span), text.getSpanEnd(span))
                            highlight.clear()
                            if (marked.toString() == "луны" && lyric.text == "Свет луны") checked.countDown()
                        }
                        return true
                    }
                })
                rows.invalidate()
            }
            assertTrue("Expected highlight without scrolling", checked.await(8, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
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
                WindowCompat.setDecorFitsSystemWindows(activity.window, false)
                activity.window.decorView.requestApplyInsets()
                val rows = activity.findViewById<LinearLayout>(R.id.textSongLayout)
                rows.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val lyric = rows.getChildAt(1) as? TextView
                        if (lyric?.text == "Строка" && lyric.getGlobalVisibleRect(Rect())) {
                            // Reserve the strip even if chord hints are disabled on the test phone.
                            val strip = activity.requireViewById<View>(R.id.textChordsSV)
                            if (strip.visibility == View.GONE) {
                                strip.visibility = View.VISIBLE
                                return false
                            }
                            rows.viewTreeObserver.removeOnPreDrawListener(this)
                            drawn.countDown()
                        }
                        return true
                    }
                })
                rows.invalidate()
            }
            assertTrue("Lyrics were not displayed", drawn.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                activity.assertBetweenBars(R.id.controlPanel, R.id.textChordsSV)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
