// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.centhis.songbook.util.Instrument

class InstrumentSettingsTest {
    @Test fun prefersMatchingTextWhenBothArePresent() {
        val files = setOf("text.txt", "ukulele.txt", "song.mp3")
        assertEquals("text.txt", Instrument.GUITAR.textFile(files))
        assertEquals("ukulele.txt", Instrument.UKULELE.textFile(files))
    }

    @Test fun eitherInstrumentCanUseTheOnlyTextWithoutCreatingAnotherFile() {
        for (instrument in Instrument.entries) {
            for (name in listOf("text.txt", "ukulele.txt")) {
                assertEquals(name, instrument.textFile(setOf("songPrefs.json", name)))
            }
            assertNull(instrument.textFile(setOf("song.mp3", "songPrefs.json")))
        }
    }
}
