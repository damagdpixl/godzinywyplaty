package pl.godzinywyplaty.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import pl.godzinywyplaty.core.Shift
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDate

/** filesDir/shifts.json: one JSON array, dates ISO, ids opaque strings owned by the UI. */
class ShiftStore(private val file: File) {

    fun load(): List<Shift> {
        if (!file.exists()) return emptyList()
        val text = try {
            file.readText()
        } catch (e: IOException) {
            return emptyList()
        }
        val arr = try {
            JSONArray(text)
        } catch (e: JSONException) {
            quarantine()
            return emptyList()
        }
        val out = ArrayList<Shift>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: continue
            out.add(
                Shift(
                    id = o.optString("id").ifEmpty { "${date}T${o.optInt("startMin")}" },
                    date = date,
                    startMin = o.optInt("startMin"),
                    endMin = o.optInt("endMin"),
                    breakMin = o.optInt("breakMin"),
                    paidBreak = o.optBoolean("paidBreak", true),
                    planned = o.optBoolean("planned"),
                    note = o.optString("note"),
                    updatedAt = o.optLong("updatedAt"),
                    deleted = o.optBoolean("deleted"),
                )
            )
        }
        return out.sortedWith(SHIFT_ORDER)
    }

    /** true when the list reached disk; on failure the previous file is untouched. */
    fun save(shifts: List<Shift>): Boolean {
        val arr = JSONArray()
        for (s in shifts.sortedWith(SHIFT_ORDER)) {
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("date", s.date.toString())
                    .put("startMin", s.startMin)
                    .put("endMin", s.endMin)
                    .put("breakMin", s.breakMin)
                    .put("paidBreak", s.paidBreak)
                    .put("planned", s.planned)
                    .put("note", s.note)
                    .put("updatedAt", s.updatedAt)
                    .put("deleted", s.deleted)
            )
        }
        return writeAtomic(file, arr.toString())
    }

    /** A corrupt file must not be overwritten by the next save — keep the only copy for recovery. */
    private fun quarantine() {
        runCatching {
            val bad = File(file.parentFile, file.name + ".bad")
            bad.delete()
            if (!file.renameTo(bad)) file.copyTo(bad, overwrite = true)
        }
    }
}

/** Calendar order — also used by Repo so the StateFlow matches the file. */
internal val SHIFT_ORDER = compareBy<Shift>({ it.date }, { it.startMin })

/**
 * Temp file + fsync + rename, so a kill mid-write leaves the live file intact
 * (rename inside one directory is atomic on Android's ext4/f2fs).
 */
internal fun writeAtomic(file: File, text: String): Boolean = runCatching {
    val tmp = File(file.parentFile, file.name + ".tmp")
    FileOutputStream(tmp).use { out ->
        out.write(text.toByteArray())
        out.fd.sync()
    }
    if (!tmp.renameTo(file)) {
        file.delete()
        tmp.renameTo(file)
    } else true
}.getOrDefault(false)
