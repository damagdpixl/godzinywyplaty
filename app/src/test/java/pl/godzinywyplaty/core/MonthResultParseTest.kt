package pl.godzinywyplaty.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression: the native core answers {"error": "..."} when it cannot parse the request —
 * e.g. a stale libgodziny_core.so whose schema predates the client (shipped 1.2.1 did that).
 * Parsing that as zeroes showed a 0 h / 0,00 zł payslip instead of an error.
 */
class MonthResultParseTest {

    @Test
    fun `a native error is raised instead of silently becoming zeroes`() {
        val error = runCatching {
            MonthResult.parse("""{"error":"missing field `overtimeDayPercent`"}""")
        }.exceptionOrNull()

        assertTrue("expected CalcError, got: $error", error is CalcError)
        assertTrue(error!!.message!!.contains("overtimeDayPercent"))
    }

    @Test
    fun `a normal answer still parses`() {
        val json = """
            {"hours":{"worked":"8.00","night":"0.00","overtime50":"0.00","overtime100":"0.00",
                      "sunday":"0.00","holiday":"0.00","saturdays":0},
             "lines":[],"brutto":"252.00","netto":"197.88","doWyplaty":"197.88","warnings":[]}
        """.trimIndent()

        val result = MonthResult.parse(json)

        assertEquals("8.00", result.workedHours)
        assertEquals("252.00", result.brutto)
        assertEquals("197.88", result.doWyplaty)
    }
}
