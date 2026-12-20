// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.os.Parcelable
import android.util.SparseArray
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.centhis.songbook.catalog.ItemAdapter
import ru.centhis.songbook.data.Item

class CatalogScrollTest {
    @Test fun badgesAreOnlyVisibleOnSongRows() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Songbook)
            val parent = RecyclerView(context).apply { layoutManager = LinearLayoutManager(context) }
            for (songs in listOf(false, true)) {
                val adapter = ItemAdapter({}, { _, _ -> }, showSongBadges = songs)
                adapter.submitList(listOf(Item("Название", "songs/example", "folder", isGuitar = true)))
                val holder = adapter.createViewHolder(parent, 0)
                adapter.bindViewHolder(holder, 0)
                with(holder.binding) {
                    assertEquals(View.VISIBLE, name.visibility)
                    for (badge in listOf(itemMp3TV, itemGuitarTV, itemUkuleleTV, songBadges)) {
                        assertEquals(if (songs) View.VISIBLE else View.GONE, badge.visibility)
                    }
                }
            }
        }
    }

    @Test fun restoresPartiallyVisibleRowAfterDataArrives() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Songbook)
            val items = List(40) { Item("Строка $it", "songs/$it", "folder") }
            fun catalog() = RecyclerView(context).apply {
                id = R.id.list
                layoutManager = LinearLayoutManager(context)
                adapter = ItemAdapter({}, { _, _ -> }, showSongBadges = false)
            }
            fun RecyclerView.drawList() {
                measure(MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(900, MeasureSpec.EXACTLY))
                layout(0, 0, measuredWidth, measuredHeight)
            }

            val original = catalog()
            (original.adapter as ItemAdapter).submitList(items)
            (original.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(15, -37)
            original.drawList()
            val state = SparseArray<Parcelable>()
            original.saveHierarchyState(state)

            val restored = catalog()
            restored.restoreHierarchyState(state)
            restored.drawList()
            (restored.adapter as ItemAdapter).submitList(items)
            restored.drawList()
            val first = restored.getChildAt(0)
            assertEquals(15, restored.getChildAdapterPosition(first))
            assertEquals(-37, first.top)
        }
    }
}
