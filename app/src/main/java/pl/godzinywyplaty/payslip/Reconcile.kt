package pl.godzinywyplaty.payslip

import pl.godzinywyplaty.core.MonthResult
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * One comparable line: what the slip says vs what the app computed.
 * [label] is a [PayslipFields] key; the screen maps it to its own string.
 * [delta] is slip - app, signed, two decimals ("-12.40", "0.00"), money or hours.
 */
data class DiffLine(
    val label: String,
    val appValue: String,
    val slipValue: String,
    val delta: String,
    val cause: Cause,
)

/** Why a line probably differs; maps to one Polish hint in the screen. */
enum class Cause { NIGHTS, OVERTIME, BONUSES, DEDUCTIONS, RATE, UNKNOWN }

enum class Verdict { OK, MINOR, MAJOR }

data class Reconciliation(val lines: List<DiffLine>, val verdict: Verdict)

/**
 * Compares the parsed slip with the app's month result. Only lines the slip actually shows are
 * compared; the verdict uses the largest money delta (hours alone can only make it MINOR).
 */
object Reconcile {

    /** A grosz is rounding noise; above 10 zł the two documents really disagree. */
    private val TOLERATED = BigDecimal("0.01")
    private val MAJOR_ABOVE = BigDecimal("10.00")

    fun compare(app: MonthResult, slip: ParsedPayslip): Reconciliation {
        val overtime = add(app.overtime50, app.overtime100)
        val multisport = app.deductions.firstOrNull { it.name.contains("multisport", true) }?.amount ?: "0.00"

        val rows = listOfNotNull(
            row(PayslipFields.BRUTTO, app.brutto, slip.brutto),
            row(PayslipFields.NETTO, app.netto, slip.netto),
            row(PayslipFields.DO_WYPLATY, app.doWyplaty, slip.doWyplaty),
            row(PayslipFields.EMERYTALNA, app.zusEmerytalna, slip.emerytalna),
            row(PayslipFields.RENTOWA, app.zusRentowa, slip.rentowa),
            row(PayslipFields.CHOROBOWA, app.zusChorobowa, slip.chorobowa),
            row(PayslipFields.ZDROWOTNA, app.zdrowotna, slip.zdrowotna),
            row(PayslipFields.PIT, app.pit, slip.pit),
            row(PayslipFields.MULTISPORT, multisport, slip.multiSport),
            row(PayslipFields.WORKED, app.workedHours, slip.workedHours),
            row(PayslipFields.NIGHT, app.nightHours, slip.nightHours),
            row(PayslipFields.OVERTIME, overtime, slip.overtimeHours),
        )

        val deltas = rows.associate { it.key to it.delta }
        fun off(key: String): Boolean = (deltas[key]?.abs() ?: BigDecimal.ZERO) > TOLERATED

        val bruttoCause = when {
            off(PayslipFields.NIGHT) -> Cause.NIGHTS
            off(PayslipFields.OVERTIME) -> Cause.OVERTIME
            off(PayslipFields.BRUTTO) && deltas.getValue(PayslipFields.BRUTTO).signum() > 0 -> Cause.BONUSES
            off(PayslipFields.WORKED) -> Cause.UNKNOWN
            off(PayslipFields.BRUTTO) -> Cause.RATE
            else -> Cause.UNKNOWN
        }

        fun causeOf(key: String): Cause = when (key) {
            PayslipFields.NIGHT -> Cause.NIGHTS
            PayslipFields.OVERTIME -> Cause.OVERTIME
            PayslipFields.MULTISPORT -> Cause.DEDUCTIONS
            PayslipFields.BRUTTO -> bruttoCause
            PayslipFields.WORKED -> Cause.UNKNOWN
            PayslipFields.NETTO ->
                if (off(PayslipFields.BRUTTO)) bruttoCause else Cause.DEDUCTIONS
            PayslipFields.DO_WYPLATY ->
                if (off(PayslipFields.NETTO)) causeOf(PayslipFields.NETTO) else Cause.DEDUCTIONS
            PayslipFields.EMERYTALNA, PayslipFields.RENTOWA, PayslipFields.CHOROBOWA,
            PayslipFields.ZDROWOTNA, PayslipFields.PIT ->
                if (off(PayslipFields.BRUTTO)) bruttoCause else Cause.DEDUCTIONS
            else -> Cause.UNKNOWN
        }

        val moneyMax = rows
            .filterNot { it.key in PayslipFields.HOURS }
            .maxOfOrNull { it.delta.abs() }
            ?: BigDecimal.ZERO
        val hoursDiffer = rows.any { it.key in PayslipFields.HOURS && it.delta.abs() > TOLERATED }

        val verdict = when {
            moneyMax > MAJOR_ABOVE -> Verdict.MAJOR
            moneyMax > TOLERATED || hoursDiffer -> Verdict.MINOR
            else -> Verdict.OK
        }

        return Reconciliation(
            lines = rows.map {
                DiffLine(it.key, it.app.money(), it.slip.money(), it.delta.signed(), causeOf(it.key))
            },
            verdict = verdict,
        )
    }

    private data class Row(val key: String, val app: BigDecimal, val slip: BigDecimal) {
        val delta: BigDecimal get() = slip - app
    }

    private fun row(key: String, appValue: String?, slipValue: String?): Row? {
        val slip = PayslipParser.amount(slipValue)?.toBigDecimalOrNull() ?: return null
        val app = PayslipParser.amount(appValue)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        return Row(key, app, slip)
    }

    private fun add(a: String, b: String): String =
        ((a.toBigDecimalOrNull() ?: BigDecimal.ZERO) + (b.toBigDecimalOrNull() ?: BigDecimal.ZERO))
            .setScale(2, RoundingMode.HALF_UP)
            .toPlainString()

    private fun BigDecimal.money(): String = setScale(2, RoundingMode.HALF_UP).toPlainString()

    private fun BigDecimal.signed(): String {
        val value = setScale(2, RoundingMode.HALF_UP)
        return if (value.signum() < 0) "-" + value.abs().toPlainString() else value.toPlainString()
    }
}
