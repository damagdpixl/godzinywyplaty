package pl.godzinywyplaty.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pl.godzinywyplaty.core.MonthAdditions
import java.io.File
import java.time.YearMonth

/**
 * Observable additions.json: the flow only changes after the file landed on disk, so the UI
 * recomputes when a sync-pulled document arrives and memory never runs ahead of disk.
 */
internal class AdditionsBook(private val file: File) {
    private val _docs = MutableStateFlow(loadAdditions(file))
    val docs: StateFlow<Map<String, MonthAdditions>> = _docs

    fun forMonth(month: YearMonth): MonthAdditions = _docs.value[month.toString()] ?: MonthAdditions()

    fun all(): Map<YearMonth, MonthAdditions> =
        _docs.value.entries.mapNotNull { (key, doc) ->
            runCatching { YearMonth.parse(key) }.getOrNull()?.let { it to doc }
        }.toMap()

    /** Serialized: sync (IO) and UI share one book; an unlocked read-modify-write loses months. */
    @Synchronized
    fun save(month: YearMonth, additions: MonthAdditions): Boolean {
        val key = month.toString()
        val current = _docs.value[key] ?: MonthAdditions()
        val next = HashMap(_docs.value)
        next[key] = additions.copy(
            updatedAt = docStamp(additions.updatedAt, current.updatedAt, System.currentTimeMillis()),
        )
        if (!writeAdditions(file, next)) return false
        _docs.value = next
        return true
    }
}
