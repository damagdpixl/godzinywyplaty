package pl.godzinywyplaty

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/**
 * Holds "today" in state. The activity calls [refresh] on ON_RESUME, so a resumed app that crossed
 * midnight or a month boundary recomputes the current day and month instead of showing the old one.
 */
class DayClock(private val clock: () -> LocalDate = { LocalDate.now() }) {
    private val _today = MutableStateFlow(clock())
    val today: StateFlow<LocalDate> = _today

    fun refresh() {
        _today.value = clock()
    }
}
