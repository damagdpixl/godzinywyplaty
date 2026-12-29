package pl.godzinywyplaty.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.godzinywyplaty.core.Settings

class SettingsMappingTest {

    @Test
    fun withNightPercentChangesOnlyNightSupplement() {
        val before = Settings(nightPercent = "20", overtimeNightPercent = "100")

        val after = before.withNightPercent("25")

        assertEquals("25", after.nightPercent)
        assertEquals("100", after.overtimeNightPercent)
        assertEquals(before.copy(nightPercent = "25"), after)
        assertEquals(Settings(nightPercent = "30"), Settings().withNightPercent("30"))
    }
}
