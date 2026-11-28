package pl.godzinywyplaty.payslip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.DeductionLine
import pl.godzinywyplaty.core.MonthResult

class ReconcileTest {

    @Test
    fun `golden slip matches the app month to the grosz`() {
        val rec = Reconcile.compare(APP, PayslipParser.parse(SLIP))

        assertEquals(Verdict.OK, rec.verdict)
        assertTrue(rec.lines.all { it.delta == "0.00" })
        assertTrue(rec.lines.any { it.label == PayslipFields.MULTISPORT })
        assertTrue(rec.lines.any { it.label == PayslipFields.NIGHT })
    }

    @Test
    fun `fewer night hours point at nights and make the verdict minor`() {
        val slip = PayslipParser.parse(SLIP).edit(PayslipFields.NIGHT, "40")
        val rec = Reconcile.compare(APP, slip)
        val night = rec.lines.first { it.label == PayslipFields.NIGHT }

        assertEquals("-8.00", night.delta)
        assertEquals(Cause.NIGHTS, night.cause)
        assertNotEquals(Verdict.OK, rec.verdict)
    }

    @Test
    fun `higher slip gross with matching hours reads as missing bonuses`() {
        val slip = PayslipParser.parse(SLIP).edit(PayslipFields.BRUTTO, "5 664,43")
        val rec = Reconcile.compare(APP, slip)
        val brutto = rec.lines.first { it.label == PayslipFields.BRUTTO }

        assertEquals("100.00", brutto.delta)
        assertEquals(Cause.BONUSES, brutto.cause)
        assertEquals(Verdict.MAJOR, rec.verdict)
    }

    private val APP = MonthResult(
        workedHours = "144.00",
        nightHours = "48.00",
        overtime50 = "4.00",
        overtime100 = "0.00",
        brutto = "5564.43",
        zusEmerytalna = "543.09",
        zusRentowa = "83.47",
        zusChorobowa = "136.33",
        zusTotal = "762.89",
        zdrowotna = "432.14",
        pit = "0.00",
        netto = "4394.40",
        deductions = listOf(DeductionLine("MultiSport", "106.73")),
        doWyplaty = "4287.67",
    )

    private val SLIP = """
        BRUTTO 5 564,43
        NETTO 4 394,40
        DO WYPŁATY 4 287,67
        Składka emerytalna 543,09
        Składka rentowa 83,47
        Składka chorobowa 136,33
        Składka zdrowotna 432,14
        Zaliczka na podatek 0,00
        MultiSport 106,73
        Godziny przepracowane 144,00
        Godziny nocne 48,00
        Godziny nadliczbowe 4,00
    """.trimIndent()
}
