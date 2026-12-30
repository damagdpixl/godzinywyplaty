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

    @Test
    fun calendarMonthFollowsRolloverButSurvivesRotation() {
        // Rotation / process restore: the saved browsed month must not snap back to the current one.
        assertEquals("2026-11" to "2026-12", syncCalendarMonth("2026-11", "2026-12", "2026-12"))
        // An untouched calendar follows a month rollover (DayClock refresh).
        assertEquals("2027-01" to "2027-01", syncCalendarMonth("2026-12", "2026-12", "2027-01"))
        // After the rollover the new month is the baseline; a later rotation stays put.
        assertEquals("2027-01" to "2027-01", syncCalendarMonth("2027-01", "2027-01", "2027-01"))
        // Browsing after the rollover survives the next rotation.
        assertEquals("2026-10" to "2027-01", syncCalendarMonth("2026-10", "2027-01", "2027-01"))
        // A second rollover while browsing keeps the browsed month, only advances the baseline.
        assertEquals("2026-10" to "2027-02", syncCalendarMonth("2026-10", "2027-01", "2027-02"))
    }
}
