package pl.godzinywyplaty.core

import org.json.JSONArray
import org.json.JSONObject
import pl.godzinywyplaty.NativeCalc
import java.time.LocalDate

/** Domain model shared by the store, the UI and the Rust engine. Money/hours are decimal strings. */
data class Shift(
    val id: String,
    val date: LocalDate,
    val startMin: Int,
    val endMin: Int,
    val breakMin: Int = 0,
    /** Per-shift override; the global Settings.breakPaid only seeds new shifts. */
    val paidBreak: Boolean = true,
    val planned: Boolean = false,
    val note: String = "",
    /** Client ms since epoch; conflict tiebreaker for sync. 0 = never stamped. */
    val updatedAt: Long = 0,
    /** Tombstone: keeps a pulled row from resurrecting a shift deleted here. */
    val deleted: Boolean = false,
) {
    /** Minutes actually worked, break included or not — decided by Settings.breakPaid at calc time. */
    val overnight: Boolean get() = endMin <= startMin
}

data class NamedAmount(val name: String, val amount: String)
data class ExtraAmount(val name: String, val amount: String, val inBrutto: Boolean = false, val inNetto: Boolean = true)

data class MonthAdditions(
    val bonuses: List<NamedAmount> = emptyList(),
    val extras: List<ExtraAmount> = emptyList(),
    val deductions: List<NamedAmount> = emptyList(),
    /** Client ms of the last local edit or applied server doc; never part of the payload. */
    val updatedAt: Long = 0,
)

data class Settings(
    val rate: String = "31.50",
    val minimumRate: String = "27.3073",
    val nightBase: String = "minimum",       // "minimum" | "own"
    val nightPercent: String = "20",
    val nightFromMin: Int = 22 * 60,
    val nightToMin: Int = 6 * 60,
    /** art. 151¹ §1 pkt 2 — overtime on an ordinary working day. */
    val overtimeDayPercent: String = "50",
    /** art. 151¹ §1 pkt 1 — overtime at night, on Sundays and on holidays. */
    val overtimeNightPercent: String = "100",
    val sundayPercent: String = "100",
    val holidayPercent: String = "100",
    val saturdayFlat: String = "250.00",
    val breakMinutes: Int = 30,
    val breakPaid: Boolean = true,
    val ppkPercent: String = "2",
    val pitUnder26: Boolean = true,
    val pitRate: String = "12",
    val pitRelief: String = "300.00",
    val multisport: String = "106.73",
    val holidays: Set<LocalDate> = emptySet(),
    val reduceMotion: Boolean = false,
    /** "system" | "pl" | "en" | "uk" | "ru" — per-app locale, applied through LocaleManager. */
    val appLanguage: String = "system",
    /** "auto" | "light" | "dark" — UI mode; "auto" follows the system. */
    val themeMode: String = "auto",
    /** Client ms of the last local edit or applied server doc; kept out of the settings payload. */
    val updatedAt: Long = 0,
)

/** Builds the JSON that crosses into Rust. All date math happens here, never in Rust. */
object MonthRequest {

    fun build(
        year: Int,
        month: Int,
        shifts: List<Shift>,
        settings: Settings,
        additions: MonthAdditions = MonthAdditions(),
    ): String {
        val days = JSONArray()
        val monthShifts = shifts
            .filter { !it.planned && it.date.year == year && it.date.monthValue == month }
            .sortedBy { it.date }

        // One `days` entry per calendar date: two shifts on one date share the 8 h daily norm.
        val byDay = linkedMapOf<LocalDate, MutableList<JSONObject>>()

        for (shift in monthShifts) {
            val segments = ArrayList<Pair<LocalDate, JSONObject>>()
            val absEnd = if (shift.overnight) shift.endMin + 1440 else shift.endMin
            var cur = shift.startMin
            while (cur < absEnd) {
                val dayIndex = cur / 1440
                val dayBase = dayIndex * 1440
                val segStart = cur - dayBase
                val segEnd = minOf(absEnd - dayBase, 1440)
                if (segEnd > segStart) {
                    segments.add(
                        shift.date.plusDays(dayIndex.toLong()) to
                            JSONObject().put("startMin", segStart).put("endMin", segEnd)
                    )
                }
                cur = dayBase + segEnd
            }
            // unpaid break consumes the last segments backwards, so a short post-midnight part spills over
            if (!shift.paidBreak && shift.breakMin > 0 && segments.isNotEmpty()) {
                var remaining = shift.breakMin
                for (i in segments.indices.reversed()) {
                    if (remaining <= 0) break
                    val (d, seg) = segments[i]
                    val segStart = seg.getInt("startMin")
                    val segEnd = seg.getInt("endMin")
                    val cut = minOf(segEnd - segStart, remaining)
                    remaining -= cut
                    if (segEnd - segStart - cut <= 0) {
                        segments.removeAt(i)
                    } else {
                        segments[i] = d to JSONObject().put("startMin", segStart).put("endMin", segEnd - cut)
                    }
                }
            }

            for ((d, seg) in segments) {
                if (seg.getInt("endMin") <= seg.getInt("startMin")) continue
                byDay.getOrPut(d) { ArrayList() }.add(seg)
            }
        }

        for ((d, segs) in byDay) {
            // Chronological for the core: an overnight tail is collected before the day's own
            // shifts, and Rust overtime walks the tail from the end of the list.
            val sorted = segs.sortedWith(compareBy({ it.getInt("startMin") }, { it.getInt("endMin") }))
            days.put(
                JSONObject()
                    .put("date", d.toString())
                    .put("dow", d.dayOfWeek.value)
                    .put("holiday", settings.holidays.contains(d))
                    .put("segments", JSONArray(sorted))
            )
        }

        val settingsJson = JSONObject()
            .put("rate", settings.rate)
            .put("minimumRate", settings.minimumRate)
            // The Rust rules accept only "rate" as the own-rate night base; "minimum" is anything else.
            .put("nightBase", if (settings.nightBase == "own") "rate" else settings.nightBase)
            .put("nightPercent", settings.nightPercent)
            .put("nightFromMin", settings.nightFromMin)
            .put("nightToMin", settings.nightToMin)
            .put("overtimeDayPercent", settings.overtimeDayPercent)
            .put("overtimeNightPercent", settings.overtimeNightPercent)
            .put("sundayPercent", settings.sundayPercent)
            .put("holidayPercent", settings.holidayPercent)
            .put("saturdayFlat", settings.saturdayFlat)
            .put("breakMinutes", settings.breakMinutes)
            .put("breakPaid", settings.breakPaid)
            .put("ppkPercent", settings.ppkPercent)
            .put("pitUnder26", settings.pitUnder26)
            .put("pitRate", settings.pitRate)
            .put("pitRelief", settings.pitRelief)

        return JSONObject()
            .put("settings", settingsJson)
            .put("days", days)
            .put("bonuses", additions.bonuses.namedToJson())
            .put("extras", additions.extras.extrasToJson())
            .put("deductions", additions.deductions.namedToJson())
            .toString()
    }

    private fun List<NamedAmount>.namedToJson(): JSONArray {
        val arr = JSONArray()
        for (item in this) arr.put(JSONObject().put("name", item.name).put("amount", item.amount))
        return arr
    }

    private fun List<ExtraAmount>.extrasToJson(): JSONArray {
        val arr = JSONArray()
        for (item in this) arr.put(
            JSONObject().put("name", item.name).put("amount", item.amount)
                .put("inBrutto", item.inBrutto).put("inNetto", item.inNetto)
        )
        return arr
    }
}

/** Single entry point used by the UI: build the request, call Rust, parse the answer. */
object Calc {
    fun month(
        year: Int,
        month: Int,
        shifts: List<Shift>,
        settings: Settings,
        additions: MonthAdditions = MonthAdditions(),
    ): MonthResult = MonthResult.parse(
        NativeCalc.summary(MonthRequest.build(year, month, shifts, settings, additions))
    )
}
