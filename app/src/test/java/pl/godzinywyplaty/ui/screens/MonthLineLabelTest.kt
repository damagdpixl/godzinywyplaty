package pl.godzinywyplaty.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.godzinywyplaty.R

class MonthLineLabelTest {

    @Test
    fun everyNativeKindMapsToItsOwnResource() {
        assertEquals(R.string.month_line_wage, monthLineLabelRes("wage", "Wynagrodzenie zasadnicze"))
        assertEquals(R.string.month_line_saturday, monthLineLabelRes("saturday", "Dodatek DWS (sobota)"))
        assertEquals(R.string.month_line_overtime, monthLineLabelRes("overtime", "Wyn. godziny nadliczbowe"))
        assertEquals(R.string.month_line_night, monthLineLabelRes("night", "Wyn. godziny nocne"))
        assertEquals(R.string.month_line_sunday, monthLineLabelRes("sunday", "Dodatek niedzielny"))
        assertEquals(R.string.month_line_holiday, monthLineLabelRes("holiday", "Dodatek świąteczny"))
    }

    @Test
    fun overtimeBonusDistinguishesFiftyPercentFromMixed() {
        assertEquals(
            R.string.month_line_overtime_bonus,
            monthLineLabelRes("overtimeBonus", "Dodatek nadliczbowe 50 %"),
        )
        assertEquals(
            R.string.month_line_overtime_bonus_mixed,
            monthLineLabelRes("overtimeBonus", "Dodatek nadliczbowe"),
        )
    }

    @Test
    fun bonusNamesAndUnknownKindsKeepTheCoreLabel() {
        assertNull(monthLineLabelRes("bonus", "Premia"))
        assertNull(monthLineLabelRes("something-new", "X"))
    }
}
