package pl.godzinywyplaty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.PlanRequest
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.core.buildShifts
import pl.godzinywyplaty.core.resolvePlan
import pl.godzinywyplaty.core.supersededPlanned
import java.time.DayOfWeek
import java.time.LocalDate

class PlanMathTest {

    private val monday = LocalDate.of(2026, 11, 2)
    private val longAgo = LocalDate.of(2026, 1, 1)

    private val monFri = setOf(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
    )
    private val monSat = monFri + DayOfWeek.SATURDAY

    private fun request(
        start: LocalDate = monday,
        weekdays: Set<DayOfWeek> = monSat,
        startMin: Int = 8 * 60,
        endMin: Int = 16 * 60,
        weeks: Int = 1,
        overwritePlanned: Boolean = false,
    ) = PlanRequest(start, weekdays, startMin, endMin, weeks, overwritePlanned)

    private fun shift(date: LocalDate, planned: Boolean = false, id: String = "s-$date") =
        Shift(id = id, date = date, startMin = 8 * 60, endMin = 16 * 60, planned = planned)

    @Test
    fun `three weeks monday to saturday gives eighteen dates`() {
        val result = resolvePlan(request(weeks = 3), emptyList(), longAgo)

        assertEquals(18, result.dates.size)
        assertEquals(18, result.dates.toSet().size)
        assertEquals(result.dates.sorted(), result.dates)
        assertEquals(monday, result.dates.first())
        assertEquals(monday.plusDays(19), result.dates.last())   // Sat of the third week
    }

    @Test
    fun `starting mid-week only counts the remaining weekdays`() {
        val wednesday = monday.plusDays(2)

        // A one-week window starts at the given date: it never back-fills the Mon/Tue already gone,
        // so the weekdays are Wed, Thu, Fri of this week plus Mon, Tue of the next.
        val result = resolvePlan(request(start = wednesday, weekdays = monFri, weeks = 1), emptyList(), wednesday)

        assertEquals(
            listOf(wednesday, wednesday.plusDays(1), wednesday.plusDays(2), wednesday.plusDays(5), wednesday.plusDays(6)),
            result.dates,
        )
        assertTrue(monday !in result.dates && monday.plusDays(1) !in result.dates)
    }

    @Test
    fun `zero weeks plans nothing and nine weeks clamps to eight`() {
        assertTrue(resolvePlan(request(weeks = 0), emptyList(), longAgo).dates.isEmpty())
        assertTrue(resolvePlan(request(weeks = -3), emptyList(), longAgo).dates.isEmpty())
        assertEquals(48, resolvePlan(request(weeks = 9), emptyList(), longAgo).dates.size)  // 8 * 6
    }

    @Test
    fun `a worked day is skipped and counted`() {
        val result = resolvePlan(request(weekdays = monFri), listOf(shift(monday)), longAgo)

        assertEquals(4, result.dates.size)
        assertTrue(monday !in result.dates)
        assertEquals(1, result.skippedWorked)
        assertEquals(0, result.skippedPlanned)
        assertEquals(0, result.toOverwrite)
    }

    @Test
    fun `a planned day is skipped unless overwrite is on`() {
        val existing = listOf(shift(monday.plusDays(1), planned = true))

        val skipped = resolvePlan(request(weekdays = monFri), existing, longAgo)
        assertEquals(4, skipped.dates.size)
        assertTrue(monday.plusDays(1) !in skipped.dates)
        assertEquals(1, skipped.skippedPlanned)
        assertEquals(0, skipped.toOverwrite)
        assertEquals(0, skipped.skippedWorked)

        val overwritten = resolvePlan(request(weekdays = monFri, overwritePlanned = true), existing, longAgo)
        assertEquals(5, overwritten.dates.size)
        assertTrue(monday.plusDays(1) in overwritten.dates)
        assertEquals(1, overwritten.toOverwrite)
        assertEquals(0, overwritten.skippedPlanned)
    }

    @Test
    fun `ids are unique and the paid break flag is applied`() {
        val req = request(weeks = 3)
        val shifts = buildShifts(resolvePlan(req, emptyList(), longAgo), req)

        assertEquals(18, shifts.size)
        assertEquals(18, shifts.map { it.id }.toSet().size)
        assertTrue(shifts.all { it.planned && it.paidBreak })
        assertEquals("plan-2026-11-02", shifts.first().id)
        assertTrue(buildShifts(resolvePlan(req, emptyList(), longAgo), req, paidBreak = false).none { it.paidBreak })
    }

    @Test
    fun `overwrite replaces legacy seeded planned rows`() {
        val existing = listOf(
            shift(monday, planned = true, id = "plan-old-2026-11-02"),
            shift(monday.plusDays(1), planned = false, id = "worked"),
        )
        val req = request(weekdays = monFri, overwritePlanned = true)

        val result = resolvePlan(req, existing, longAgo)
        val written = buildShifts(result, req)

        assertEquals(listOf("plan-old-2026-11-02"), supersededPlanned(existing, written))
        // Simulate Repo apply: tombstone superseded ids, upsert written rows by id.
        val stale = supersededPlanned(existing, written).toSet()
        val rows = LinkedHashMap<String, Shift>()
        existing.filterNot { it.id in stale }.forEach { rows[it.id] = it }
        written.forEach { rows[it.id] = it }
        assertEquals(1, rows.values.count { it.date == monday && it.planned })
        assertEquals(existing[1], rows["worked"])
        assertTrue(rows.values.groupBy { it.date }.values.all { day -> day.count { it.planned } <= 1 })
    }

    @Test
    fun `an end before the start is accepted as an overnight shift`() {
        val req = request(weekdays = monFri, startMin = 22 * 60, endMin = 6 * 60)

        val shifts = buildShifts(resolvePlan(req, emptyList(), longAgo), req)

        assertEquals(5, shifts.size)
        assertTrue(shifts.all { it.overnight && it.startMin == 1320 && it.endMin == 360 })
    }

    @Test
    fun `dates before today are ignored`() {
        val result = resolvePlan(request(weekdays = monFri, weeks = 2), emptyList(), monday.plusDays(5))

        assertEquals(5, result.dates.size)          // only the Mon–Fri of the second week
        assertEquals(monday.plusDays(7), result.dates.first())
        assertEquals(0, result.skippedWorked + result.skippedPlanned)
    }
}
