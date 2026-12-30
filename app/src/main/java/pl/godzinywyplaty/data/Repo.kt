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
import pl.godzinywyplaty.widget.MonthWidget
import java.io.File
import java.time.YearMonth

/**
 * File-backed Repository. Everything is read once at construction (two small files plus prefs),
 * every write goes to disk before the StateFlow changes, so memory never runs ahead of disk.
 * The internal constructor takes the stores and a post-write hook directly so JVM tests can
 * exercise the write paths without an Android Context.
 */
class Repo internal constructor(
    private val shiftStore: ShiftStore,
    private val settingsStore: SettingsStore,
    private val additionsBook: AdditionsBook,
    private val onWrite: () -> Unit,
) : Repository {

    constructor(context: Context) : this(
        ShiftStore(File(context.applicationContext.filesDir, "shifts.json")),
        SettingsStore(context.applicationContext),
        AdditionsBook(File(context.applicationContext.filesDir, "additions.json")),
        { MonthWidget.refresh(context.applicationContext) },
    ) {
        // Last construction wins: a recreated activity's Repo is the one the UI writes through.
        synchronized(Repo::class.java) { instance = this }
    }

    /** Disk truth: live rows plus tombstones. [_shifts] is the tombstone-free view the UI gets. */
    @Volatile private var all: List<Shift> = shiftStore.load()
    private val lock = Any()

    private val _shifts = MutableStateFlow(all.filterNot { it.deleted })
    private val _settings = MutableStateFlow(settingsStore.load())

    override val shifts: StateFlow<List<Shift>> = _shifts
    override val settings: StateFlow<Settings> = _settings
    override val additions: StateFlow<Map<String, MonthAdditions>> = additionsBook.docs

    override fun allShifts(): List<Shift> = all

    override fun additionsFor(month: YearMonth): MonthAdditions = additionsBook.forMonth(month)

    override fun saveAdditions(month: YearMonth, additions: MonthAdditions): Boolean {
        val ok = additionsBook.save(month, additions)
        if (ok) notifyWrite()
        return ok
    }

    override fun allAdditions(): Map<YearMonth, MonthAdditions> = additionsBook.all()

    /** Single-edit path: the edit is the newest truth, so it always gets a fresh stamp. */
    override fun saveShift(shift: Shift) {
        upsert(listOf(shift.copy(updatedAt = System.currentTimeMillis())))
    }

    /** Batch upsert; rows already stamped (sync) keep their stamp, unstamped (UI) ones get now. */
    override fun saveShifts(shifts: List<Shift>): Boolean {
        if (shifts.isEmpty()) return true
        val now = System.currentTimeMillis()
        return upsert(shifts.map { if (it.updatedAt > 0) it else it.copy(updatedAt = now) })
    }

    /** Tombstone, not row removal: a pull from another device must not resurrect the shift. */
    override fun deleteShift(id: String) {
        synchronized(lock) {
            val existing = all.firstOrNull { it.id == id } ?: return
            write(all.map { if (it.id == id) existing.copy(updatedAt = System.currentTimeMillis(), deleted = true) else it })
        }
    }

    override fun saveSettings(settings: Settings): Boolean = synchronized(lock) {
        val next = settings.copy(
            updatedAt = docStamp(settings.updatedAt, _settings.value.updatedAt, System.currentTimeMillis()),
        )
        if (settingsStore.save(next)) {
            _settings.value = next
            notifyWrite()
            true
        } else false
    }

    private fun upsert(incoming: List<Shift>): Boolean = synchronized(lock) {
        val byId = LinkedHashMap<String, Shift>(all.size + incoming.size)
        all.forEach { byId[it.id] = it }
        incoming.forEach { byId[it.id] = it }
        write(byId.values.toList())
    }

    private fun write(next: List<Shift>): Boolean {
        val sorted = next.sortedWith(SHIFT_ORDER)
        return if (shiftStore.save(sorted)) {
            all = sorted
            _shifts.value = sorted.filterNot { it.deleted }
            notifyWrite()
            true
        } else false
    }

    /** Best-effort repaint; a launcher failure must never fail a save that already reached disk. */
    private fun notifyWrite() {
        runCatching { onWrite() }
    }

    companion object {
        @Volatile private var instance: Repo? = null

        /** One writer per process (council non-negotiable); sync must reuse the app's Repo. */
        fun get(context: Context): Repo = instance ?: synchronized(Repo::class.java) {
            instance ?: Repo(context).also { instance = it }
        }
    }
}

/** A pulled document keeps its newer stamp; an equal or older stamp is a local edit and gets [now]. */
internal fun docStamp(incoming: Long, current: Long, now: Long): Long = if (incoming > current) incoming else now

internal fun loadAdditions(file: File): MutableMap<String, MonthAdditions> {
    val out = HashMap<String, MonthAdditions>()
    if (!file.exists()) return out
    val root = runCatching { JSONObject(file.readText()) }.getOrNull() ?: run {
        quarantineFile(file)
        return out
    }
    for (key in root.keys()) {
        val o = root.optJSONObject(key) ?: continue
        out[key] = o.toMonthAdditions().copy(updatedAt = o.optLong("updatedAt"))
    }
    // Pre-sync installs stored documents without a stamp; stamp them once so they upload.
    val now = System.currentTimeMillis()
    val stale = out.filterValues { it.updatedAt == 0L }.keys
    if (stale.isNotEmpty()) {
        stale.forEach { out[it] = out.getValue(it).copy(updatedAt = now) }
        writeAdditions(file, out)
    }
    return out
}

/** Keep the only copy of a corrupt file for recovery instead of overwriting it on the next save. */
private fun quarantineFile(file: File) {
    runCatching {
        val bad = File(file.parentFile, file.name + ".bad")
        bad.delete()
        if (!file.renameTo(bad)) file.copyTo(bad, overwrite = true)
    }
}

internal fun writeAdditions(file: File, map: Map<String, MonthAdditions>): Boolean =
    writeAtomic(file, JSONObject(map.mapValues { (_, a) -> a.toJson().put("updatedAt", a.updatedAt) }).toString())

internal fun MonthAdditions.toJson(): JSONObject = JSONObject()
    .put("bonuses", JSONArray(bonuses.map { it.toJson() }))
    .put("extras", JSONArray(extras.map { it.toJson() }))
    .put("deductions", JSONArray(deductions.map { it.toJson() }))

internal fun JSONObject.toMonthAdditions(): MonthAdditions = MonthAdditions(
    bonuses = optJSONArray("bonuses").named(),
    extras = optJSONArray("extras").extras(),
    deductions = optJSONArray("deductions").named(),
)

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
