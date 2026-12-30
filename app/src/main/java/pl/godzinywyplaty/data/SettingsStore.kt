package pl.godzinywyplaty.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import pl.godzinywyplaty.core.Settings
import java.time.LocalDate

/** The SharedPreferences file and payload key, shared with the pre-super.onCreate theme read. */
internal const val SETTINGS_PREFS = "godziny_settings"
internal const val SETTINGS_PAYLOAD_KEY = "settings_v1"
internal const val SETTINGS_STAMP_KEY = "settings_updated_v1"

/** The two prefs keys the store owns, abstracted so JVM tests can exercise load/save. */
internal interface SettingsPrefs {
    fun payload(): String?
    fun stamp(): Long
    /** Persist the one-time sync stamp for a pre-sync payload (async is fine). */
    fun seedStamp(stamp: Long)
    /** One atomic write of both keys; true when the commit reached disk. */
    fun write(payload: String, stamp: Long): Boolean
}

private class AndroidSettingsPrefs(private val prefs: SharedPreferences) : SettingsPrefs {
    override fun payload(): String? = prefs.getString(SETTINGS_PAYLOAD_KEY, null)
    override fun stamp(): Long = prefs.getLong(SETTINGS_STAMP_KEY, 0)
    override fun seedStamp(stamp: Long) {
        prefs.edit().putLong(SETTINGS_STAMP_KEY, stamp).apply()
    }
    override fun write(payload: String, stamp: Long): Boolean =
        prefs.edit().putString(SETTINGS_PAYLOAD_KEY, payload).putLong(SETTINGS_STAMP_KEY, stamp).commit()
}

/**
 * Preferences "godziny_settings": the payload under settings_v1, its sync stamp beside it under
 * settings_updated_v1 (kept out of the payload so store, wire and older builds agree).
 * Unknown keys are ignored and missing ones fall back to Settings() defaults,
 * so older and newer builds can read each other's file.
 */
class SettingsStore internal constructor(private val prefs: SettingsPrefs) {

    constructor(context: Context) : this(
        AndroidSettingsPrefs(
            context.applicationContext.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        )
    )

    fun load(): Settings {
        val o = prefs.payload()
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return Settings()
        var stamp = prefs.stamp()
        if (stamp == 0L) {
            // A blob from a pre-sync build has no stamp; the stored payload is the current edit.
            stamp = System.currentTimeMillis()
            prefs.seedStamp(stamp)
        }
        return o.toSettings().copy(updatedAt = stamp)
    }

    /** true when the prefs write reached disk (commit, not apply). */
    fun save(s: Settings): Boolean = prefs.write(s.toJson().toString(), s.updatedAt)
}

/** The settings payload exactly as stored and sent to /sync; [Settings.updatedAt] is not part of it. */
internal fun Settings.toJson(): JSONObject = JSONObject()
    .put("rate", rate)
    .put("minimumRate", minimumRate)
    .put("nightBase", nightBase)
    .put("nightPercent", nightPercent)
    .put("nightFromMin", nightFromMin)
    .put("nightToMin", nightToMin)
    .put("overtimeDayPercent", overtimeDayPercent)
    .put("overtimeNightPercent", overtimeNightPercent)
    .put("sundayPercent", sundayPercent)
    .put("holidayPercent", holidayPercent)
    .put("saturdayFlat", saturdayFlat)
    .put("breakMinutes", breakMinutes)
    .put("breakPaid", breakPaid)
    .put("ppkPercent", ppkPercent)
    .put("pitUnder26", pitUnder26)
    .put("pitRate", pitRate)
    .put("pitRelief", pitRelief)
    .put("multisport", multisport)
    .put("holidays", JSONArray(holidays.sorted().map { it.toString() }))
    .put("reduceMotion", reduceMotion)
    .put("appLanguage", appLanguage)
    .put("themeMode", themeMode)

internal fun JSONObject.toSettings(): Settings {
    val d = Settings()
    return Settings(
        rate = optString("rate", d.rate),
        minimumRate = optString("minimumRate", d.minimumRate),
        nightBase = optString("nightBase", d.nightBase),
        nightPercent = optString("nightPercent", d.nightPercent),
        nightFromMin = optInt("nightFromMin", d.nightFromMin),
        nightToMin = optInt("nightToMin", d.nightToMin),
        overtimeDayPercent = optString(
            "overtimeDayPercent",
            optString("overtimeFirst2hPercent", d.overtimeDayPercent),
        ),
        overtimeNightPercent = optString(
            "overtimeNightPercent",
            optString("overtimeBeyondPercent", d.overtimeNightPercent),
        ),
        sundayPercent = optString("sundayPercent", d.sundayPercent),
        holidayPercent = optString("holidayPercent", d.holidayPercent),
        saturdayFlat = optString("saturdayFlat", d.saturdayFlat),
        breakMinutes = optInt("breakMinutes", d.breakMinutes),
        breakPaid = optBoolean("breakPaid", d.breakPaid),
        ppkPercent = optString("ppkPercent", d.ppkPercent),
        pitUnder26 = optBoolean("pitUnder26", d.pitUnder26),
        pitRate = optString("pitRate", d.pitRate),
        pitRelief = optString("pitRelief", d.pitRelief),
        multisport = optString("multisport", d.multisport),
        holidays = optJSONArray("holidays")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                runCatching { LocalDate.parse(arr.optString(i)) }.getOrNull()
            }.toSet()
        } ?: d.holidays,
        reduceMotion = optBoolean("reduceMotion", d.reduceMotion),
        appLanguage = optString("appLanguage", d.appLanguage),
        themeMode = optString("themeMode", d.themeMode),
    )
}
