package pl.godzinywyplaty.core

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/** One payslip line: label, kind (wage/night/overtime/…), amount as 2-dp string. */
data class Line(val label: String, val kind: String, val amount: String)

data class ExtraLine(val name: String, val amount: String)
data class DeductionLine(val name: String, val amount: String)

/** The native core rejected the request (bad schema, bad rates). Carries the Rust error text. */
class CalcError(message: String) : Exception(message)

/** Parsed response of NativeCalc.summary. All money/hours stay strings — no floats. */
data class MonthResult(
    val workedHours: String = "0.00",
    val nightHours: String = "0.00",
    val overtime50: String = "0.00",
    val overtime100: String = "0.00",
    val sundayHours: String = "0.00",
    val holidayHours: String = "0.00",
    val saturdays: Int = 0,
    val lines: List<Line> = emptyList(),
    val brutto: String = "0.00",
    val zusEmerytalna: String = "0.00",
    val zusRentowa: String = "0.00",
    val zusChorobowa: String = "0.00",
    val zusTotal: String = "0.00",
    val zdrowotna: String = "0.00",
    val pit: String = "0.00",
    val ppk: String = "0.00",
    val netto: String = "0.00",
    val extras: List<ExtraLine> = emptyList(),
    val deductions: List<DeductionLine> = emptyList(),
    val doWyplaty: String = "0.00",
    val warnings: List<String> = emptyList(),
) {
    companion object {
        fun parse(json: String): MonthResult {
            val o = JSONObject(json)
            // The native core answers {"error": "..."} on a bad request (e.g. a stale .so whose
            // schema does not match the client). Parsing that as zeroes would silently show
            // 0 h / 0,00 zł — throw instead so the caller can surface the failure.
            o.optString("error").takeIf { it.isNotBlank() }?.let { throw CalcError(it) }
            val h = o.optJSONObject("hours") ?: JSONObject()
            val z = o.optJSONObject("zus") ?: JSONObject()
            return MonthResult(
                workedHours = h.optString("worked", "0.00"),
                nightHours = h.optString("night", "0.00"),
                overtime50 = h.optString("overtime50", "0.00"),
                overtime100 = h.optString("overtime100", "0.00"),
                sundayHours = h.optString("sunday", "0.00"),
                holidayHours = h.optString("holiday", "0.00"),
                saturdays = h.optInt("saturdays", 0),
                lines = o.optJSONArray("lines").mapObjects { Line(it.optString("label"), it.optString("kind"), it.optString("amount")) },
                brutto = o.optString("brutto", "0.00"),
                zusEmerytalna = z.optString("emerytalna", "0.00"),
                zusRentowa = z.optString("rentowa", "0.00"),
                zusChorobowa = z.optString("chorobowa", "0.00"),
                zusTotal = z.optString("total", "0.00"),
                zdrowotna = o.optString("zdrowotna", "0.00"),
                pit = o.optString("pit", "0.00"),
                ppk = o.optString("ppk", "0.00"),
                netto = o.optString("netto", "0.00"),
                extras = o.optJSONArray("extras").mapObjects { ExtraLine(it.optString("name"), it.optString("amount")) },
                deductions = o.optJSONArray("deductions").mapObjects { DeductionLine(it.optString("name"), it.optString("amount")) },
                doWyplaty = o.optString("doWyplaty", "0.00"),
                warnings = o.optJSONArray("warnings").strings(),
            )
        }
    }
}

private inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) out.add(f(optJSONObject(i) ?: JSONObject()))
    return out
}

private fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) out.add(optString(i))
    return out
}

/** Formatting helpers. Money arrives already rounded from Rust. */
object Money {
    /** "5564.43" -> "5 564,43 zł" (non-breaking space, Polish comma). */
    fun zl(amount: String): String {
        val normalized = amount.replace(',', '.').toBigDecimalOrNull() ?: BigDecimal.ZERO
        val fixed = normalized.setScale(2, RoundingMode.HALF_UP).toPlainString()
        val intPart = fixed.substringBefore('.')
        val frac = fixed.substringAfter('.')
        val grouped = intPart.reversed().chunked(3).joinToString("\u00A0").reversed()
        return "$grouped,$frac\u00A0zł"
    }

    /** "48.00" -> "48 h" / "0.50" -> "0,5 h" */
    fun hours(hours: String): String {
        val d = hours.replace(',', '.').toBigDecimalOrNull() ?: BigDecimal.ZERO
        val s = d.stripTrailingZeros().toPlainString().replace('.', ',')
        return "$s h"
    }

    /** Parses user input ("31,5", "31.50") into a canonical decimal string, or null. */
    fun parseInput(raw: String, scale: Int = 2): String? {
        val t = raw.trim().replace(',', '.').replace("\u00A0", "").replace(" ", "")
        if (t.isEmpty()) return null
        val d = t.toBigDecimalOrNull() ?: return null
        if (d < BigDecimal.ZERO) return null
        return d.setScale(scale, RoundingMode.HALF_UP).toPlainString()
    }
}
