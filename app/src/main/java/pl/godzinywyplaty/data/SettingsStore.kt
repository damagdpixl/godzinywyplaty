package pl.godzinywyplaty.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import pl.godzinywyplaty.core.Settings
import java.time.LocalDate

/**
 * Preferences "godziny_settings", one JSON blob under settings_v1.
 * Unknown keys are ignored and missing ones fall back to Settings() defaults,
 * so older and newer builds can read each other's file.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("godziny_settings", Context.MODE_PRIVATE)

    fun load(): Settings {
        val d = Settings()
        val o = prefs.getString(KEY, null)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return d
        return Settings(
            rate = o.optString("rate", d.rate),
            minimumRate = o.optString("minimumRate", d.minimumRate),
            nightBase = o.optString("nightBase", d.nightBase),
            nightPercent = o.optString("nightPercent", d.nightPercent),
            nightFromMin = o.optInt("nightFromMin", d.nightFromMin),
            nightToMin = o.optInt("nightToMin", d.nightToMin),
            overtimeDayPercent = o.optString(
                "overtimeDayPercent",
                o.optString("overtimeFirst2hPercent", d.overtimeDayPercent),
            ),
            overtimeNightPercent = o.optString(
                "overtimeNightPercent",
                o.optString("overtimeBeyondPercent", d.overtimeNightPercent),
            ),
            sundayPercent = o.optString("sundayPercent", d.sundayPercent),
            holidayPercent = o.optString("holidayPercent", d.holidayPercent),
            saturdayFlat = o.optString("saturdayFlat", d.saturdayFlat),
            breakMinutes = o.optInt("breakMinutes", d.breakMinutes),
            breakPaid = o.optBoolean("breakPaid", d.breakPaid),
            ppkPercent = o.optString("ppkPercent", d.ppkPercent),
            pitUnder26 = o.optBoolean("pitUnder26", d.pitUnder26),
            pitRate = o.optString("pitRate", d.pitRate),
            pitRelief = o.optString("pitRelief", d.pitRelief),
            multisport = o.optString("multisport", d.multisport),
            holidays = o.optJSONArray("holidays")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    runCatching { LocalDate.parse(arr.optString(i)) }.getOrNull()
                }.toSet()
            } ?: d.holidays,
            reduceMotion = o.optBoolean("reduceMotion", d.reduceMotion),
            appLanguage = o.optString("appLanguage", d.appLanguage),
            themeMode = o.optString("themeMode", d.themeMode),
        )
    }

    fun save(s: Settings) {
        val json = JSONObject()
            .put("rate", s.rate)
            .put("minimumRate", s.minimumRate)
            .put("nightBase", s.nightBase)
            .put("nightPercent", s.nightPercent)
            .put("nightFromMin", s.nightFromMin)
            .put("nightToMin", s.nightToMin)
            .put("overtimeDayPercent", s.overtimeDayPercent)
            .put("overtimeNightPercent", s.overtimeNightPercent)
            .put("sundayPercent", s.sundayPercent)
            .put("holidayPercent", s.holidayPercent)
            .put("saturdayFlat", s.saturdayFlat)
            .put("breakMinutes", s.breakMinutes)
            .put("breakPaid", s.breakPaid)
            .put("ppkPercent", s.ppkPercent)
            .put("pitUnder26", s.pitUnder26)
            .put("pitRate", s.pitRate)
            .put("pitRelief", s.pitRelief)
            .put("multisport", s.multisport)
            .put("holidays", JSONArray(s.holidays.sorted().map { it.toString() }))
            .put("reduceMotion", s.reduceMotion)
            .put("appLanguage", s.appLanguage)
            .put("themeMode", s.themeMode)
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    private companion object {
        const val KEY = "settings_v1"
    }
}
