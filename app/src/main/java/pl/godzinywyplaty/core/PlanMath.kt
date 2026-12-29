package pl.godzinywyplaty.core

import java.time.DayOfWeek
import java.time.LocalDate

/** A batch-plan request. Times are minute-of-day and only copied onto the produced shifts. */
data class PlanRequest(
    val startDate: LocalDate,
    val weekdays: Set<DayOfWeek>,
    val startMin: Int,
    val endMin: Int,
    val weeks: Int,
    val overwritePlanned: Boolean = false,
)

/** Dates the plan would write, in order, plus why the other dates were left out. */
data class PlanResult(
    val dates: List<LocalDate>,
    val skippedWorked: Int,
    val skippedPlanned: Int,
    val toOverwrite: Int,
)

private const val MAX_WEEKS = 8

/**
 * Resolves a batch plan against existing shifts. Pure: today is a parameter, no clock, no holidays.
 * A worked day is never taken; a planned day only with [PlanRequest.overwritePlanned].
 */
fun resolvePlan(request: PlanRequest, existing: List<Shift>, today: LocalDate): PlanResult {
    // weeks = 0 (or less) means "nothing to plan"; only positive counts get the upper clamp.
    if (request.weeks <= 0) return PlanResult(emptyList(), 0, 0, 0)
    val worked = existing.filterNot { it.planned }.map { it.date }.toHashSet()
    val planned = existing.filter { it.planned }.map { it.date }.toHashSet()

    val dates = ArrayList<LocalDate>()
    var skippedWorked = 0
    var skippedPlanned = 0
    var toOverwrite = 0

    // Walking day by day is what keeps the result unique and sorted without a distinct() pass.
    for (i in 0 until request.weeks.coerceIn(1, MAX_WEEKS) * 7) {
        val date = request.startDate.plusDays(i.toLong())
        if (date < today || date.dayOfWeek !in request.weekdays) continue
        when {
            date in worked -> skippedWorked++
            date in planned && !request.overwritePlanned -> skippedPlanned++
            else -> {
                if (date in planned) toOverwrite++
                dates.add(date)
            }
        }
    }
    return PlanResult(dates, skippedWorked, skippedPlanned, toOverwrite)
}

/** planned = true shifts. Ids are date-based, so re-planning a day replaces instead of duplicating. */
fun buildShifts(
    result: PlanResult,
    request: PlanRequest,
    paidBreak: Boolean = true,
): List<Shift> = result.dates.map { date ->
    Shift(
        id = "plan-$date",
        date = date,
        startMin = request.startMin,
        endMin = request.endMin,
        paidBreak = paidBreak,
        planned = true,
    )
}

/**
 * Legacy planned rows superseded by [written]: same date, different id. The apply path tombstones
 * them so re-planning with "overwrite" leaves exactly one planned row per date.
 */
internal fun supersededPlanned(existing: List<Shift>, written: List<Shift>): List<String> {
    val dates = written.map { it.date }.toSet()
    val ids = written.map { it.id }.toSet()
    return existing
        .filter { it.planned && !it.deleted && it.date in dates && it.id !in ids }
        .map { it.id }
}
