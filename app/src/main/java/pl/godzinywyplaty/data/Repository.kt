package pl.godzinywyplaty.data

import kotlinx.coroutines.flow.StateFlow
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import java.time.YearMonth

/** Single source of truth for the app and the widget. Backed by JSON on disk, no database. */
interface Repository {
    val shifts: StateFlow<List<Shift>>
    val settings: StateFlow<Settings>

    /** Every row including tombstones — sync pushes them; the UI only ever sees [shifts]. */
    fun allShifts(): List<Shift> = shifts.value

    fun additionsFor(month: YearMonth): MonthAdditions
    /** Every month with a document — sync pushes them; the UI asks per month. */
    fun allAdditions(): Map<YearMonth, MonthAdditions>
    fun saveAdditions(month: YearMonth, additions: MonthAdditions)
    fun saveShift(shift: Shift)
    fun saveShifts(shifts: List<Shift>)
    fun deleteShift(id: String)
    fun saveSettings(settings: Settings)
}
