package ru.centhis.songbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.centhis.songbook.reader.LyricsTracker
import ru.centhis.songbook.reader.lyricWords

class RecoveryTest {
    @Test
    fun resumesAfterSkippingTwentyWords() {
        val opening = words("we sing")
        val skipped = words("over the hills we wander ".repeat(4))
        val resumed = words("stars shine brightly tonight until morning")
        val tracker = LyricsTracker(opening + skipped + resumed)
        val resumedStart = opening.size + skipped.size

        assertEquals(opening.lastIndex, tracker.accept("we sing", true))
        assertNull(tracker.accept("brightly", true))
        assertEquals(resumedStart + 3, tracker.accept("stars shine brightly tonight", true))
        assertEquals(resumedStart + 5, tracker.accept("until morning", true))
    }

    @Test
    fun recoversFrenchVerseFromSparseRecognitionAfterFiftyWords() {
        val opening = words("j'attends encore")
        val skipped = words("sur les chemins de pierre ".repeat(10))
        val resumed = words(
            "la lumière danse au bord de l'horizon où " +
                "se dessinent doucement les constellations avant le matin"
        )
        val tracker = LyricsTracker(opening + skipped + resumed)
        val resumedStart = opening.size + skipped.size

        assertEquals(opening.lastIndex, tracker.accept("j'attends encore", true))
        assertNull(tracker.accept("lumiere", true))
        assertEquals(
            resumedStart + resumed.indexOf("constellations"),
            tracker.accept("[unk] horizon euh constellations", true)
        )
        assertEquals(resumedStart + resumed.lastIndex, tracker.accept("avant le matin", true))
    }

    @Test
    fun sparseFinalsRecoverRussianVerseMoreThanOneHundredWordsAway() {
        val opening = words("мы поём")
        val skipped = words("по дороге к далёкому морю ".repeat(21))
        val resumed = words(
            "корабли плывут сквозь дождь по ночному морю рассвет раскрасит небо над волнами"
        )
        val tracker = LyricsTracker(opening + skipped + resumed)
        val resumedStart = opening.size + skipped.size

        assertEquals(opening.lastIndex, tracker.accept("мы поём", true))
        assertNull(tracker.accept("[unk] корабли ага", true))
        assertEquals(resumedStart + 7, tracker.accept("мм [unk] рассвет", true))
        assertEquals(resumedStart + resumed.lastIndex, tracker.accept("небо [unk] волнами", true))
    }

    @Test
    fun revisedPartialDoesNotSupplyAnAnchorForLaterFinals() {
        val opening = words("walk with me")
        val skipped = words("as the soft breezes blow ".repeat(10))
        val resumed = words(
            "lighthouse guards the shore beneath a golden sunrise over our quiet sleeping harbor"
        )
        val tracker = LyricsTracker(opening + skipped + resumed)
        val resumedStart = opening.size + skipped.size

        assertEquals(opening.lastIndex, tracker.accept("walk with me", true))
        assertNull(tracker.accept("lighthouse", false))
        assertNull(tracker.accept("background chatter", false))
        assertNull(tracker.accept("sunrise", true))
        assertEquals(resumedStart + resumed.lastIndex, tracker.accept("harbor", true))
    }

    @Test
    fun repeatedCommonWordsDoNotJumpToDistantChorus() {
        val chorus = words("we are home tonight")
        val bridge = words("soft winds carry echoes onward ".repeat(20))
        val approach = words("silver lanterns awaken before dawn")
        val tracker = LyricsTracker(chorus + bridge + approach + chorus)
        val approachStart = chorus.size + bridge.size

        assertEquals(chorus.lastIndex, tracker.accept("we are home tonight", true))
        assertNull(tracker.accept("we", true))
        assertNull(tracker.accept("are", true))
        assertNull(tracker.accept("we are", true))
        assertNull(tracker.accept("we are", false))
        assertNull(tracker.accept("we are", true))
        assertEquals(approachStart + 2, tracker.accept("silver lanterns awaken", true))
        assertEquals(approachStart + approach.lastIndex, tracker.accept("before dawn", true))
        assertEquals(
            approachStart + approach.size + chorus.lastIndex,
            tracker.accept("we are home tonight", true)
        )
    }

    @Test fun eachStreamCanResumeFromTheOtherStreamsProgress() {
        val lyrics = words("the morning sky " + "over the hill ".repeat(30) + "underneath our lanterns")
        val first = LyricsTracker(lyrics)
        val second = first.independentTracker()
        val index = first.accept("underneath our lanterns", true)!!
        assertEquals(lyrics.lastIndex, index)
        second.follow(index - 2)
        assertEquals(index, second.accept("lanterns", false))
        second.follow(0, rewind = true)
        assertEquals(1, second.accept("morning", false))
    }

    private fun words(lyrics: String): List<String> = lyricWords(lyrics).map { lyrics.substring(it) }
}
