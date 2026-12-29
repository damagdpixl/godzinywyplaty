package pl.godzinywyplaty.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.godzinywyplaty.core.Money

class FieldSyncTest {

    private val canonical: (String) -> String? = { Money.parseInput(it, 2) }

    @Test
    fun unchangedInitialKeepsTypedText() {
        assertEquals("30,0", syncedFieldText("30.00", "30.00", "30,0", canonical))
    }

    @Test
    fun externalChangeReplacesStaleText() {
        assertEquals("32.00", syncedFieldText("32.00", "30.00", "30.00", canonical))
    }

    @Test
    fun ownCanonicalisationKeepsTypedText() {
        assertEquals("31,5", syncedFieldText("31.50", "30.00", "31,5", canonical))
    }

    @Test
    fun externalChangeWithInvalidTextResetsToInitial() {
        assertEquals("32.00", syncedFieldText("32.00", "30.00", "abc", canonical))
    }
}
