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

    fun additionsFor(month: YearMonth): MonthAdditions
    fun saveAdditions(month: YearMonth, additions: MonthAdditions)
    fun saveShift(shift: Shift)
    fun saveShifts(shifts: List<Shift>)
    fun deleteShift(id: String)
    fun saveSettings(settings: Settings)
}
