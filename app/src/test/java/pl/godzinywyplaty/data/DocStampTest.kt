package pl.godzinywyplaty.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DocStampTest {

    @Test
    fun pulledDocumentKeepsItsNewerStamp() = assertEquals(200L, docStamp(200, 100, 999))

    @Test
    fun localEditGetsNowOnEqualOrOlderStamp() {
        assertEquals(999L, docStamp(100, 100, 999)) // UI copies the current document, stamp included
        assertEquals(999L, docStamp(50, 100, 999))
        assertEquals(999L, docStamp(0, 0, 999)) // first save on a fresh install
    }
}
