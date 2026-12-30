package pl.godzinywyplaty.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import java.time.YearMonth

/** Single source of truth for the app and the widget. Backed by JSON on disk, no database. */
interface Repository {
    val shifts: StateFlow<List<Shift>>
    val settings: StateFlow<Settings>
    /** Observable additions documents keyed by `YYYY-MM`; updates when a pulled doc is saved. */
    val additions: StateFlow<Map<String, MonthAdditions>> get() = MutableStateFlow(emptyMap())

    /** Every row including tombstones — sync pushes them; the UI only ever sees [shifts]. */
    fun allShifts(): List<Shift> = shifts.value

    fun additionsFor(month: YearMonth): MonthAdditions
    /** Every month with a document — sync pushes them; the UI asks per month. */
    fun allAdditions(): Map<YearMonth, MonthAdditions>
    /** true when the document reached disk. */
    fun saveAdditions(month: YearMonth, additions: MonthAdditions): Boolean
    fun saveShift(shift: Shift)
    /** true when the rows reached disk. */
    fun saveShifts(shifts: List<Shift>): Boolean
    fun deleteShift(id: String)
    /** true when the document reached disk. */
    fun saveSettings(settings: Settings): Boolean
}
