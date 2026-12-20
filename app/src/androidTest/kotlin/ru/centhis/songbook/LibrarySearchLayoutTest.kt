// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.content.res.Configuration
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.centhis.songbook.catalog.SearchResultAdapter
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryQuery
import ru.centhis.songbook.data.SearchEntry
import ru.centhis.songbook.databinding.ActivityCatalogBinding
import ru.centhis.songbook.databinding.ActivityLibrarySearchBinding

class LibrarySearchLayoutTest {
    @Test fun searchFitsBesideFilterAndRecyclesHighlightedRowsInBothThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val base = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { uiMode = night }
                )
                val context = ContextThemeWrapper(base, R.style.Theme_Songbook)
                val inflater = LayoutInflater.from(context)
                val density = context.resources.displayMetrics.density
                val width = MeasureSpec.makeMeasureSpec((360 * density).toInt(), MeasureSpec.EXACTLY)
                val height = MeasureSpec.makeMeasureSpec((640 * density).toInt(), MeasureSpec.EXACTLY)
                val catalog = ActivityCatalogBinding.inflate(inflater)
                catalog.root.measure(width, height)
                assertTrue(catalog.librarySearch.measuredWidth >= 48 * density)
                assertTrue(catalog.mainSearchET.measuredWidth >= 200 * density)
                val search = ActivityLibrarySearchBinding.inflate(inflater)
                search.clearQuery.visibility = View.VISIBLE
                search.root.measure(width, height)
                assertTrue(search.query.measuredWidth >= 200 * density)
                assertTrue(search.results.measuredHeight > 0)

                var selected: Item? = null
                val adapter = SearchResultAdapter { selected = it }
                val song = Item("Рассвет", "Б/Рассвет", "folder")
                adapter.submitList(LibraryQuery("свет").find(listOf(
                    SearchEntry("А", Item("Маяк", "А/Маяк", "folder"), listOf("Горит свет")),
                    SearchEntry("Б", song, listOf("Утро")),
                )))
                val holder = adapter.createViewHolder(search.results, 0)
                adapter.bindViewHolder(holder, 1)
                val snippet = holder.binding.excerpt.text as Spanned
                val span = snippet.getSpans(0, snippet.length, ForegroundColorSpan::class.java).single()
                assertEquals("свет", snippet.substring(snippet.getSpanStart(span), snippet.getSpanEnd(span)))
                holder.itemView.performClick()
                assertEquals("А/Маяк", selected?.source)
                adapter.bindViewHolder(holder, 0)
                assertEquals(View.GONE, holder.binding.excerpt.visibility)
                holder.itemView.performClick()
                assertEquals(song, selected)
            }
        }
    }
}
