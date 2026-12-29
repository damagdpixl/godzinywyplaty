package pl.godzinywyplaty.payslip

import java.math.BigDecimal

/**
 * Stable keys shared by the parser, the reconciler and the edit form.
 * The UI maps each key to its own string resource, so no Polish lives here.
 */
object PayslipFields {
    const val BRUTTO = "brutto"
    const val NETTO = "netto"
    const val DO_WYPLATY = "do_wyplaty"
    const val EMERYTALNA = "emerytalna"
    const val RENTOWA = "rentowa"
    const val CHOROBOWA = "chorobowa"
    const val ZDROWOTNA = "zdrowotna"
    const val PIT = "pit"
    const val PIT_PERCENT = "pit_percent"
    const val MULTISPORT = "multisport"
    const val WORKED = "godziny_przepracowane"
    const val NIGHT = "godziny_nocne"
    const val OVERTIME = "nadliczbowe"
    const val RATE = "stawka"

    val ALL = listOf(
        BRUTTO, NETTO, DO_WYPLATY, EMERYTALNA, RENTOWA, CHOROBOWA, ZDROWOTNA,
        PIT, PIT_PERCENT, MULTISPORT, WORKED, NIGHT, OVERTIME, RATE,
    )
    val HOURS = setOf(WORKED, NIGHT, OVERTIME)
}

/** One recognised value. [name] is a [PayslipFields] key; [value] is canonical ("5564.43") or null. */
data class Field(val name: String, val value: String?, val confidence: Float)

/**
 * What was read off the slip. [fields] is the single source of truth (one entry per key, in
 * [PayslipFields.ALL] order), so values and confidences cannot drift apart.
 */
data class ParsedPayslip(
    val fields: List<Field> = PayslipFields.ALL.map { Field(it, null, 0f) },
    val rawText: String = "",
) {
    fun value(name: String): String? = fields.firstOrNull { it.name == name }?.value

    val brutto: String? get() = value(PayslipFields.BRUTTO)
    val netto: String? get() = value(PayslipFields.NETTO)
    val doWyplaty: String? get() = value(PayslipFields.DO_WYPLATY)
    val emerytalna: String? get() = value(PayslipFields.EMERYTALNA)
    val rentowa: String? get() = value(PayslipFields.RENTOWA)
    val chorobowa: String? get() = value(PayslipFields.CHOROBOWA)
    val zdrowotna: String? get() = value(PayslipFields.ZDROWOTNA)
    val pit: String? get() = value(PayslipFields.PIT)
    val pitPercent: String? get() = value(PayslipFields.PIT_PERCENT)
    val multiSport: String? get() = value(PayslipFields.MULTISPORT)
    val workedHours: String? get() = value(PayslipFields.WORKED)
    val nightHours: String? get() = value(PayslipFields.NIGHT)
    val overtimeHours: String? get() = value(PayslipFields.OVERTIME)
    val rate: String? get() = value(PayslipFields.RATE)

    val isEmpty: Boolean get() = fields.all { it.value.isNullOrBlank() }

    /** User edit of one row: keep the typed text, mark it as certain. */
    fun edit(name: String, raw: String): ParsedPayslip = copy(
        fields = fields.map {
            if (it.name == name) it.copy(value = raw.trim().ifBlank { null }, confidence = 1f) else it
        },
    )

    /** Snapshot for saving: typed text ("5 564,43") becomes canonical ("5564.43") where possible. */
    fun cleaned(): ParsedPayslip = copy(
        fields = fields.map { f -> f.value?.let { f.copy(value = PayslipParser.amount(it) ?: it) } ?: f },
    )
}

/**
 * Regex parser for OCR'd Polish payslips. Pure Kotlin: unit-testable without Android.
 *
 * Tolerates: missing diacritics, commas vs dots, spaces/NBSP/dot thousands separators,
 * a label split across two lines, and a percent column before the amount.
 * Limitation: a value must sit on the label line or the line below it.
 */
object PayslipParser {

    fun parse(raw: String): ParsedPayslip {
        val lines = normalize(raw).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fields = SPECS.map { spec ->
            val hit = extract(lines, spec)
            val value = hit?.let { if (spec.key == PayslipFields.MULTISPORT) it.first.removePrefix("-") else it.first }
            Field(spec.key, value, hit?.second ?: 0f)
        }
        return ParsedPayslip(fields, rawText = raw)
    }

    /** Cheap sanity check that a photo is a payslip at all (used before showing the form). */
    fun looksLikePayslip(raw: String): Boolean {
        val text = normalize(raw)
        return HINTS.count { text.contains(it) } >= 2
    }

    /** Lenient user input -> canonical 2-dp string: "5 564,43", "5564.43", "31,5" -> "5564.43" / "31.50". */
    fun amount(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = AMOUNT.find(raw.replace('\u00A0', ' ')) ?: return null
        return toDecimal(match.value)
    }

    private enum class Kind { MONEY, HOURS, PERCENT }

    private class Spec(val key: String, val kind: Kind = Kind.MONEY, val labels: List<Regex>)

    private fun re(pattern: String) = Regex(pattern)

    // Hours must start a line: "Wynagrodzenie godziny nadliczbowe 126,00" is money, not hours.
    private const val START = """^[^\p{L}\d]{0,3}"""

    private val SPECS = listOf(
        Spec(PayslipFields.BRUTTO, labels = listOf(re("""\bbrutto\b"""))),
        Spec(PayslipFields.NETTO, labels = listOf(re("""\bnetto\b"""))),
        Spec(
            PayslipFields.DO_WYPLATY,
            labels = listOf(re("""\bdo\s*wyplaty\b"""), re("""\bdo\s*przelewu\b""")),
        ),
        Spec(PayslipFields.EMERYTALNA, labels = listOf(re("""\bemerytaln"""))),
        Spec(PayslipFields.RENTOWA, labels = listOf(re("""\brentow"""))),
        Spec(PayslipFields.CHOROBOWA, labels = listOf(re("""\bchorobow"""))),
        Spec(PayslipFields.ZDROWOTNA, labels = listOf(re("""\bzdrowotn"""))),
        Spec(
            PayslipFields.PIT,
            labels = listOf(re("""\b(zaliczka\s+na\s+podatek|podatek\s+do\s+urzedu|podatek|pit)\b""")),
        ),
        Spec(
            PayslipFields.PIT_PERCENT,
            Kind.PERCENT,
            labels = listOf(
                re("""\b(procent|stawka)\s+podatku\b"""),
                re("""\bzaliczka\s+na\s+podatek\b"""),
                re("""\bpodatek\b"""),
            ),
        ),
        Spec(PayslipFields.MULTISPORT, labels = listOf(re("""\bmulti\s*sport\b"""))),
        Spec(
            PayslipFields.WORKED,
            Kind.HOURS,
            listOf(re("""$START(godzin\w*\s+przepracowan\w*|przepracowan\w*\s+godzin\w*|przepracowano)""")),
        ),
        Spec(
            PayslipFields.NIGHT,
            Kind.HOURS,
            listOf(re("""$START(godzin\w*\s+nocn\w*|godzin\w*\s+w\s+nocy|praca\s+w\s+nocy)""")),
        ),
        Spec(
            PayslipFields.OVERTIME,
            Kind.HOURS,
            listOf(re("""$START(godzin\w*\s+nadliczb\w*|nadgodzin\w*)""")),
        ),
        Spec(
            PayslipFields.RATE,
            labels = listOf(re("""\b(stawka\s+godzinow\w*|stawka\s+za\s+godzin\w*|stawka\s+brutto)\b""")),
        ),
    )

    /** Money-ish token: grouped thousands (space or dot), then a decimal comma/dot with 1–2 digits. */
    private val AMOUNT = Regex("""-?(?:\d{1,3}(?:[ \u00A0]+\d{3}|\.\d{3})+|\d+)(?:\s?[.,]\s?\d{1,2})?""")

    private val HINTS = listOf("brutto", "netto", "wyplat", "skladk", "podatek", "pasek")

    private val PL = mapOf('ą' to 'a', 'ć' to 'c', 'ę' to 'e', 'ł' to 'l', 'ń' to 'n', 'ó' to 'o', 'ś' to 's', 'ź' to 'z', 'ż' to 'z')

    private fun normalize(raw: String): String = buildString(raw.length) {
        for (c in raw.lowercase()) append(if (c == '\u00A0') ' ' else PL[c] ?: c)
    }

    private fun extract(lines: List<String>, spec: Spec): Pair<String, Float>? {
        for (i in lines.indices) {
            val line = lines[i]
            var matched = false
            for (label in spec.labels) {
                val m = label.find(line) ?: continue
                matched = true
                pick(line.substring(m.range.last + 1), spec.kind)?.let { return it to 0.9f }
                if (i + 1 < lines.size && !isLabelLine(lines[i + 1])) {
                    pick(lines[i + 1], spec.kind)?.let { return it to 0.55f }
                }
                break
            }
            if (matched || i + 1 >= lines.size) continue
            // label split over two lines: "Skladka" / "emerytalna 543,09"
            val joined = line + " " + lines[i + 1]
            for (label in spec.labels) {
                val m = label.find(joined) ?: continue
                // only a label that starts on this line and ends on the next one is a split label
                if (m.range.first >= line.length) continue
                pick(joined.substring(m.range.last + 1), spec.kind)?.let { return it to 0.55f }
            }
        }
        return null
    }

    /** A line that names another field must never be read as the previous field's wrapped value. */
    private fun isLabelLine(line: String): Boolean =
        SPECS.any { spec -> spec.labels.any { it.containsMatchIn(line) } }

    /** First amount after the label; skips a leading percent column ("9,76% 543,09"). */
    private fun pick(tail: String, kind: Kind): String? {
        val matches = AMOUNT.findAll(tail).toList()
        if (matches.isEmpty()) return null
        if (kind == Kind.PERCENT) {
            val percent = matches.firstOrNull { followsPercent(tail, it) } ?: return null
            return toDecimal(percent.value)?.let { BigDecimal(it).stripTrailingZeros().toPlainString() }
        }
        val first = matches.first()
        val chosen = if (followsPercent(tail, first)) matches.getOrNull(1) ?: return null else first
        return toDecimal(chosen.value)
    }

    private fun followsPercent(tail: String, m: MatchResult): Boolean =
        tail.substring(m.range.last + 1).trimStart().startsWith("%")

    /** "5 564,43" / "4.394,40" / "5564.43" / "543 ,09" -> "5564.43" style; null when no digits. */
    private fun toDecimal(raw: String): String? {
        val t = raw.replace('\u00A0', ' ').trim()
        val negative = t.startsWith('-')
        val s = t.removePrefix("-").replace(" ", "")
        if (s.isEmpty()) return null
        val sep = maxOf(s.lastIndexOf('.'), s.lastIndexOf(','))
        val fracLen = if (sep >= 0) s.length - sep - 1 else 0
        val whole: String
        val frac: String
        if (sep >= 0 && fracLen in 1..2) {
            whole = s.substring(0, sep).filter { it.isDigit() }
            frac = s.substring(sep + 1).filter { it.isDigit() }.padEnd(2, '0')
        } else {
            // three or more digits after the last separator means it separated thousands
            whole = s.filter { it.isDigit() }
            frac = "00"
        }
        val digits = whole.trimStart('0').ifEmpty { "0" }
        return (if (negative) "-" else "") + digits + "." + frac
    }
}
