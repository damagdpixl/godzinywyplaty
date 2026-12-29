package pl.godzinywyplaty

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class DayClockTest {

    @Test
    fun refreshAdvancesTodayAndMonth() {
        var now = LocalDate.of(2026, 12, 31)
        val clock = DayClock { now }
        assertEquals(LocalDate.of(2026, 12, 31), clock.today.value)

        now = LocalDate.of(2027, 1, 1)
        clock.refresh()

        assertEquals(LocalDate.of(2027, 1, 1), clock.today.value)
        assertEquals(YearMonth.of(2027, 1), YearMonth.from(clock.today.value))
    }
}
