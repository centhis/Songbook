package ru.centhis.songbook.dropbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DbxSyncPolicyTest {
    @Test
    fun missingLocalFileDownloadsEvenWhenSizesMatch() {
        assertEquals(Transfer.DOWNLOAD, chooseTransfer(false, 0, 0, 0, 0))
    }

    @Test
    fun equalSizeSkipsTransferEvenWhenTimestampsDiffer() {
        assertNull(chooseTransfer(true, 10, 1, 10, 2))
        assertNull(chooseTransfer(true, 10, 2, 10, 1))
    }

    @Test
    fun unequalSizeUsesTimestampToChooseTheNewerFile() {
        assertEquals(Transfer.DOWNLOAD, chooseTransfer(true, 10, 1, 20, 2))
        assertEquals(Transfer.UPLOAD, chooseTransfer(true, 10, 2, 20, 1))
        assertNull(chooseTransfer(true, 10, 1, 20, 1))
    }

    @Test
    fun queueRetainsOrderDuplicatesAndInteriorEmptyEntries() {
        assertEquals(
            listOf("artist/song", "", "artist/other", "artist/song"),
            decodeDeletionQueue("artist/song;;artist/other;artist/song;;"),
        )
        assertEquals(emptyList<String>(), decodeDeletionQueue(""))
    }
}
