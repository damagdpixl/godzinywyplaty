package pl.godzinywyplaty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    @Test
    fun themeModeOverrideFollowsTheStoredValue() {
        assertTrue(resolveDark("dark", systemDark = false))
        assertTrue(resolveDark("dark", systemDark = true))
        assertFalse(resolveDark("light", systemDark = true))
        assertFalse(resolveDark("light", systemDark = false))
        assertTrue(resolveDark("auto", systemDark = true))
        assertFalse(resolveDark("auto", systemDark = false))
        assertTrue(resolveDark("unknown", systemDark = true))
        assertFalse(resolveDark("unknown", systemDark = false))
    }

    @Test
    fun storedThemeModeReadsThePayloadAndFallsBackToAuto() {
        assertEquals("dark", storedThemeMode("""{"themeMode":"dark","rate":"40.00"}"""))
        assertEquals("light", storedThemeMode("""{"themeMode":"light"}"""))
        assertEquals("auto", storedThemeMode("""{"rate":"40.00"}"""))
        assertEquals("auto", storedThemeMode(""))
        assertEquals("auto", storedThemeMode(null))
        assertEquals("auto", storedThemeMode("{not json"))
    }
}
