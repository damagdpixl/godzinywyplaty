package pl.godzinywyplaty.payslip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayslipParserTest {

    @Test
    fun `real October slip parses to the grosz`() {
        val slip = PayslipParser.parse(REAL_SLIP)

        assertEquals("5564.43", slip.brutto)
        assertEquals("4394.40", slip.netto)
        assertEquals("4287.67", slip.doWyplaty)
        assertEquals("543.09", slip.emerytalna)
        assertEquals("83.47", slip.rentowa)
        assertEquals("136.33", slip.chorobowa)
        assertEquals("432.14", slip.zdrowotna)
        assertEquals("0.00", slip.pit)
        assertEquals("12", slip.pitPercent)
        assertEquals("106.73", slip.multiSport)
        assertEquals("144.00", slip.workedHours)
        assertEquals("48.00", slip.nightHours)
        assertEquals("4.00", slip.overtimeHours)
        assertEquals("31.50", slip.rate)

        assertTrue(PayslipParser.looksLikePayslip(REAL_SLIP))
        assertEquals(14, slip.fields.size)
        val weak = slip.fields.filter { it.value != null && it.confidence < 0.8f }
        assertTrue("worth checking: $weak", weak.isEmpty())
    }

    @Test
    fun `noisy OCR with missing accents and odd separators still parses`() {
        val slip = PayslipParser.parse(NOISY_SLIP)

        assertEquals("5564.43", slip.brutto)
        assertEquals("4394.40", slip.netto)
        assertEquals("4287.67", slip.doWyplaty)
        assertEquals("543.09", slip.emerytalna)
        assertEquals("83.47", slip.rentowa)
        assertEquals("136.33", slip.chorobowa)
        assertEquals("432.14", slip.zdrowotna)
        assertEquals("106.73", slip.multiSport)
        assertEquals("31.50", slip.rate)
        assertEquals("12", slip.pitPercent)

        // Amount wrapped onto the line below its label: found, but flagged for checking.
        val emerytalna = slip.fields.first { it.name == PayslipFields.EMERYTALNA }
        assertEquals("543.09", emerytalna.value)
        assertTrue(emerytalna.confidence < 0.8f)

        // Label itself split over two lines: still found, flagged.
        val worked = slip.fields.first { it.name == PayslipFields.WORKED }
        assertEquals("144.00", worked.value)
        assertTrue(worked.confidence < 0.8f)
    }

    @Test
    fun `next line fallback does not steal another field`() {
        val slip = PayslipParser.parse("Składka emerytalna\nSkładka rentowa 83,47")

        assertNull(slip.emerytalna)
        assertEquals("83.47", slip.rentowa)
        val rentowa = slip.fields.first { it.name == PayslipFields.RENTOWA }
        assertEquals(0.9f, rentowa.confidence, 0.0001f)
    }

    @Test
    fun `slip without night hours leaves the field null`() {
        val slip = PayslipParser.parse(NO_NIGHT_SLIP)

        assertEquals("4800.00", slip.brutto)
        assertEquals("3769.16", slip.netto)
        assertEquals("3769.16", slip.doWyplaty)
        assertEquals("160.00", slip.workedHours)
        assertEquals("0.00", slip.overtimeHours)
        assertNull(slip.nightHours)
    }

    @Test
    fun `garbage text returns all-null fields and does not throw`() {
        val slip = PayslipParser.parse("Zażółć gęślą jaźń.\n123 456,78 zł\nNic tu nie ma.")

        assertEquals(PayslipFields.ALL.size, slip.fields.size)
        assertTrue(slip.fields.all { it.value == null })
        assertTrue(slip.isEmpty)
        assertFalse(PayslipParser.looksLikePayslip("Zażółć gęślą jaźń.\nNic tu nie ma."))
    }

    // Anonymised October 2026 slip matching docs/contracts.md: 144 h, 48 night, 4 overtime.
    private val REAL_SLIP = """
        PASEK WYPŁATY
        Okres: październik 2026
        Pracownik: Jan Nowak
        Stanowisko: Operator produkcji
        Stawka godzinowa: 31,50 zł

        Wynagrodzenie zasadnicze                4 536,00
        Dodatek DWS (sobota)                      250,00
        Premia jakościowa                         163,64
        Premia frekwencyjna                       163,64
        Wynagrodzenie godziny nadliczbowe         126,00
        Dodatek za pracę w porze nocnej           262,15
        Dodatek nadliczbowy 50%                    63,00
        ------------------------------------------------
        BRUTTO                                  5 564,43

        Składka emerytalna 9,76%                  543,09
        Składka rentowa 1,5%                       83,47
        Składka chorobowa 2,45%                   136,33
        Składka zdrowotna 9%                      432,14
        Zaliczka na podatek (12%)                   0,00
        ------------------------------------------------
        NETTO                                   4 394,40

        Ekwiwalent za pranie                       25,00
        MultiSport                               -106,73
        ------------------------------------------------
        DO WYPŁATY                              4 287,67

        Godziny przepracowane                     144,00
        Godziny nocne                              48,00
        Godziny nadliczbowe                         4,00
        Procent podatku                              12%
    """.trimIndent()

    private val NOISY_SLIP = """
        PASEK WYPLATY
        Okres: pazdziernik 2026
        Stawka godzinowa : 31.50 zl

        Wynagrodzenie zasadnicze        4 536,00
        Premia jakosciowa                 163.64
        Premia frekwencyjna               163,64
        Wynagrodzenie godziny nadliczbowe 126,00
        Dodatek za prace w porze nocnej   262,15
        Dodatek nadliczbowy 50%            63,00

        BRUTTO                          5 564.43

        Skladka emerytalna   9,76 %
        543.09
        Skladka rentowa 1,5%   83,47
        Skladka chorobowa 2,45% 136.33
        Skladka zdrowotna 9 %   432,14
        Zaliczka na podatek    0,00

        NETTO                           4.394,40

        MultiSport                      -106.73
        DO WYPLATY                      4 287,67

        Godziny
        przepracowane           144,00
        Godziny nocne                    48,00
        Godziny nadliczbowe               4,00
        Procent podatku                    12 %
    """.trimIndent()

    private val NO_NIGHT_SLIP = """
        PASEK WYPŁATY
        Okres: wrzesień 2026
        Stawka godzinowa 30,00
        Wynagrodzenie zasadnicze 4 800,00
        BRUTTO 4 800,00
        Składka emerytalna 9,76% 468,48
        Składka rentowa 1,5% 72,00
        Składka chorobowa 2,45% 117,60
        Składka zdrowotna 9% 372,76
        Zaliczka na podatek 0,00
        NETTO 3 769,16
        DO WYPŁATY 3 769,16
        Godziny przepracowane 160,00
        Godziny nadliczbowe 0,00
    """.trimIndent()
}
