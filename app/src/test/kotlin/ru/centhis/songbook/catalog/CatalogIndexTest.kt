// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.centhis.songbook.data.Item

class CatalogIndexTest {
    private fun items(vararg names: String) = names.map { Item(it, it, "folder") }.groupByInitial()

    @Test fun lettersUseFirstPositionIgnoringCase() {
        val entries = items("Air", "alt-J", "Muse", "Ария", "ася", "Ёлка")
        assertEquals(listOf(Section("A", 0), Section("M", 2), Section("А", 3), Section("Ё", 5)), entries.sections())
    }

    @Test fun digitsAndSymbolsShareOneSection() {
        val entries = items(" 42", "Abba", "[live]", "Би-2", "🎵")
        assertEquals(listOf(" 42", "[live]", "🎵", "Abba", "Би-2"), entries.map { it.name })
        assertEquals(listOf(Section("#", 0), Section("A", 3), Section("Б", 4)), entries.sections())
    }

    @Test fun searchRecomputesLettersAndPositions() {
        val entries = items("Air", "Alone", "Gone", "Muse")
        assertEquals(listOf(Section("A", 0), Section("G", 1)), entries.filter { "one" in it.name }.sections())
        assertEquals(emptyList<Section>(), entries.filter { "missing" in it.name }.sections())
    }

    @Test fun dragCanReachEverySectionAndClampsOutsideBounds() {
        assertEquals(0, sectionAt(-20f, 300, 60))
        for (i in 0..59) assertEquals(i, sectionAt(i * 5f + 2, 300, 60))
        assertEquals(59, sectionAt(300f, 300, 60))
        assertEquals(59, sectionAt(500f, 300, 60))
    }
}
