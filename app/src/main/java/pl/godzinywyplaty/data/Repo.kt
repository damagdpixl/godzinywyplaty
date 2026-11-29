package pl.godzinywyplaty.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import pl.godzinywyplaty.core.ExtraAmount
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.NamedAmount
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import java.io.File
import java.time.YearMonth

/**
 * File-backed Repository. Everything is read once at construction (two small files plus prefs),
 * every write goes to disk before the StateFlow changes, so memory never runs ahead of disk.
 */
class Repo(context: Context) : Repository {

    private val app = context.applicationContext
    private val shiftStore = ShiftStore(File(app.filesDir, "shifts.json"))
    private val settingsStore = SettingsStore(app)

    private val _shifts = MutableStateFlow(shiftStore.load())
    private val _settings = MutableStateFlow(settingsStore.load())
    private val additionsByMonth = readAdditions(File(app.filesDir, "additions.json"))

    override val shifts: StateFlow<List<Shift>> = _shifts
    override val settings: StateFlow<Settings> = _settings

    override fun additionsFor(month: YearMonth): MonthAdditions =
        additionsByMonth[month.toString()] ?: MonthAdditions()

    override fun saveAdditions(month: YearMonth, additions: MonthAdditions) {
        val next = HashMap(additionsByMonth)
        next[month.toString()] = additions
        if (writeAdditions(File(app.filesDir, "additions.json"), next)) {
            additionsByMonth.clear()
            additionsByMonth.putAll(next)
        }
    }

    override fun saveShift(shift: Shift) {
        commit(_shifts.value.filterNot { it.id == shift.id } + shift)
    }

    /** One atomic write for a whole batch: replace by id, append the rest. */
    override fun saveShifts(shifts: List<Shift>) {
        if (shifts.isEmpty()) return
        val incoming = shifts.associateBy { it.id }
        commit(_shifts.value.filterNot { it.id in incoming } + incoming.values)
    }

    override fun deleteShift(id: String) {
        commit(_shifts.value.filterNot { it.id == id })
    }

    override fun saveSettings(settings: Settings) {
        settingsStore.save(settings)
        _settings.value = settings
    }

    private fun commit(next: List<Shift>) {
        val sorted = next.sortedWith(SHIFT_ORDER)
        if (shiftStore.save(sorted)) _shifts.value = sorted
    }
}

internal fun readAdditions(file: File): MutableMap<String, MonthAdditions> {
    val out = HashMap<String, MonthAdditions>()
    val root = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return out
    for (key in root.keys()) {
        val o = root.optJSONObject(key) ?: continue
        out[key] = MonthAdditions(
            bonuses = o.optJSONArray("bonuses").named(),
            extras = o.optJSONArray("extras").extras(),
            deductions = o.optJSONArray("deductions").named(),
        )
    }
    return out
}

internal fun writeAdditions(file: File, map: Map<String, MonthAdditions>): Boolean =
    writeAtomic(file, JSONObject(map.mapValues { (_, a) -> a.toJson() }).toString())

private fun MonthAdditions.toJson(): JSONObject = JSONObject()
    .put("bonuses", JSONArray(bonuses.map { it.toJson() }))
    .put("extras", JSONArray(extras.map { it.toJson() }))
    .put("deductions", JSONArray(deductions.map { it.toJson() }))

private fun NamedAmount.toJson(): JSONObject = JSONObject().put("name", name).put("amount", amount)

private fun ExtraAmount.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("amount", amount)
    .put("inBrutto", inBrutto)
    .put("inNetto", inNetto)

private fun JSONArray?.named(): List<NamedAmount> {
    if (this == null) return emptyList()
    val out = ArrayList<NamedAmount>(length())
    for (i in 0 until length()) {
        val o = optJSONObject(i) ?: continue
        out.add(NamedAmount(o.optString("name"), o.optString("amount")))
    }
    return out
}

private fun JSONArray?.extras(): List<ExtraAmount> {
    if (this == null) return emptyList()
    val out = ArrayList<ExtraAmount>(length())
    for (i in 0 until length()) {
        val o = optJSONObject(i) ?: continue
        out.add(
            ExtraAmount(
                name = o.optString("name"),
                amount = o.optString("amount"),
                inBrutto = o.optBoolean("inBrutto"),
                inNetto = o.optBoolean("inNetto", true),
            )
        )
    }
    return out
}
