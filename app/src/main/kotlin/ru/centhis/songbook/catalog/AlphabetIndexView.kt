// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import kotlin.math.abs
import kotlin.math.ceil

class AlphabetIndexView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val accent = context.getColor(R.color.sb_accent)
    private val onAccent = context.getColor(R.color.sb_on_accent)
    private val muted = context.getColor(R.color.sb_muted)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 14 * dp
    }
    private lateinit var list: RecyclerView
    private lateinit var preview: TextView
    private val manager get() = list.layoutManager as LinearLayoutManager
    private var sections = emptyList<Section>()
    private var selected = 0

    fun bind(list: RecyclerView, preview: TextView) {
        this.list = list
        this.preview = preview
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = update()
        })
    }

    fun submit(items: List<Item>) {
        finishGesture()
        sections = items.sections()
        selected = 0
        stateDescription = sections.firstOrNull()?.label
        invalidate()
        list.post { update() }
    }

    private fun update() {
        val show = sections.size > 1 && (list.canScrollVertically(1) || list.canScrollVertically(-1))
        if (show != isVisible) {
            if (!show) finishGesture()
            visibility = if (show) VISIBLE else INVISIBLE
            list.post { list.updatePaddingRelative(end = if (isVisible) measuredWidth else list.paddingStart) }
        }
        if (!show || isPressed) return
        val first = manager.findFirstVisibleItemPosition()
        // The final sections may be too short to align with the top of the viewport.
        if (!list.canScrollVertically(1) && sections[selected].position >= first) return
        val index = sections.indexOfLast { it.position <= first }
        if (index >= 0 && index != selected) highlight(index)
    }

    private fun highlight(index: Int) {
        selected = index
        stateDescription = sections[index].label
        invalidate()
    }

    private val inset get() = minOf((10 * dp).toInt(), height / 4)
    private val trackHeight get() = height - 2 * inset
    private fun centerOf(index: Int) = inset + (index + 0.5f) * trackHeight / sections.size
    private fun indexAt(y: Float) = sectionAt(y - inset, trackHeight, sections.size)

    override fun onDraw(canvas: Canvas) {
        if (sections.isEmpty()) return
        val step = trackHeight.toFloat() / sections.size
        val stride = ceil(20 * dp / step).toInt().coerceAtLeast(1)
        val x = width / 2f
        val baseline = -(paint.ascent() + paint.descent()) / 2
        sections.forEachIndexed { i, section ->
            val y = centerOf(i)
            val active = i == selected
            if (!active && (i % stride != 0 || abs(i - selected) * step < 18 * dp)) {
                return@forEachIndexed
            }
            if (active) {
                paint.color = accent
                canvas.drawCircle(x, y, minOf(14 * dp, maxOf(10 * dp, step / 2)), paint)
            }
            paint.color = if (active) onAccent else muted
            canvas.drawText(section.label, x, y + baseline, paint)
        }
    }

    private fun jump(index: Int): Boolean {
        val section = sections.getOrNull(index) ?: return false
        list.stopScroll()
        highlight(index)
        manager.scrollToPositionWithOffset(section.position, 0)
        if (isPressed) {
            preview.text = section.label
            val limit = (height - preview.height).coerceAtLeast(0).toFloat()
            preview.y = (centerOf(index) - preview.height / 2f).coerceIn(0f, limit)
            preview.visibility = VISIBLE
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sections.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                isPressed = true
                jump(indexAt(event.y))
            }
            MotionEvent.ACTION_MOVE -> if (isPressed) {
                val index = indexAt(event.y)
                if (index != selected) jump(index)
            }
            MotionEvent.ACTION_UP -> {
                finishGesture()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> finishGesture()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun finishGesture() {
        if (!isPressed) return
        isPressed = false
        preview.visibility = INVISIBLE
        parent.requestDisallowInterceptTouchEvent(false)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> jump(selected - 1)
        KeyEvent.KEYCODE_DPAD_DOWN -> jump(selected + 1)
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = true
        if (selected > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (selected < sections.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> jump(selected + 1)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> jump(selected - 1)
        else -> super.performAccessibilityAction(action, arguments)
    }
}
