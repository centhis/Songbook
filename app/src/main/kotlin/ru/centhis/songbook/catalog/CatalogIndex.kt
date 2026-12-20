// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import ru.centhis.songbook.data.Item

internal data class Section(val label: String, val position: Int)

private fun Item.initial(): String {
    val first = name.firstOrNull { !it.isWhitespace() }
    return if (first != null && first.isLetter()) first.uppercaseChar().toString() else "#"
}

// Keep the library order within each section, including the combined symbol and digit section.
internal fun List<Item>.groupByInitial(): List<Item> {
    val groups = groupBy { it.initial() }
    return buildList(size) {
        addAll(groups["#"].orEmpty())
        for ((label, items) in groups) if (label != "#") addAll(items)
    }
}

internal fun List<Item>.sections(): List<Section> = buildList {
    this@sections.forEachIndexed { position, item ->
        val label = item.initial()
        if (lastOrNull()?.label != label) add(Section(label, position))
    }
}

internal fun sectionAt(y: Float, height: Int, count: Int): Int =
    (y * count / height).toInt().coerceIn(0, count - 1)
