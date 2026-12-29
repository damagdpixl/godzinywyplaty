package pl.godzinywyplaty.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavPolicyTest {

    @Test
    fun backTargetMapsEveryRoute() {
        assertEquals(Route.Home, backTarget(Route.Month, Route.Home))
        assertEquals(Route.Calendar, backTarget(Route.Add, Route.Calendar))
        assertEquals(Route.Home, backTarget(Route.Calendar, Route.Home))
        assertEquals(Route.Month, backTarget(Route.Payslip, Route.Month))
        assertEquals(Route.Settings, backTarget(Route.Account, Route.Home))
        assertNull(backTarget(Route.Home, Route.Home))
        assertNull(backTarget(Route.Settings, Route.Home))
    }

    @Test
    fun tabsShownOnlyOnTabRoutes() {
        assertTrue(showsTabs(Route.Home))
        assertTrue(showsTabs(Route.Month))
        assertTrue(showsTabs(Route.Calendar))
        assertTrue(showsTabs(Route.Settings))
        assertFalse(showsTabs(Route.Add))
        assertFalse(showsTabs(Route.Payslip))
        assertFalse(showsTabs(Route.Account))
    }
}
