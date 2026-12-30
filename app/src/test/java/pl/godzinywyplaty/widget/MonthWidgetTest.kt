package pl.godzinywyplaty.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.core.MonthResult

class MonthWidgetTest {

    @Test
    fun failedCalculationShowsDashNotZero() {
        assertEquals("—", widgetAmount(null))
    }

    @Test
    fun resultShowsFormattedNetto() {
        assertEquals(Money.zl("1234.50"), widgetAmount(MonthResult(netto = "1234.50")))
        assertEquals(Money.zl("0.00"), widgetAmount(MonthResult()))
    }
}
