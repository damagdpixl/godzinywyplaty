package pl.godzinywyplaty.auth

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.data.Repo
import pl.godzinywyplaty.data.Repository
import pl.godzinywyplaty.data.toJson
import pl.godzinywyplaty.data.toMonthAdditions
import pl.godzinywyplaty.data.toSettings
import java.time.LocalDate
import java.time.YearMonth

data class SyncReport(val pushed: Int, val applied: Int, val conflicts: Int, val pulled: Int)

/** Server-sequence cursor. Kept apart from the token prefs so a wiped login cannot rewind sync. */
internal interface CursorStore {
    fun load(): Long
    fun save(seq: Long)
}

internal class PrefsCursor(context: Context) : CursorStore {
    private val prefs = context.applicationContext.getSharedPreferences("gw_sync", Context.MODE_PRIVATE)
    override fun load(): Long = prefs.getLong("cursor", 0L)
    override fun save(seq: Long) {
        prefs.edit().putLong("cursor", seq).commit()
    }
}

/**
 * push-then-pull per docs/sync-contract.md. A failed push throws before anything is written, so a
 * dead network never costs her a row; the cursor only advances after the pulled page is on disk.
 */
class SyncEngine internal constructor(
    private val repo: Repository,
    private val auth: AuthClient,
    private val cursor: CursorStore,
) {
    constructor(repo: Repository, auth: AuthClient, context: Context) : this(repo, auth, PrefsCursor(context))

    /** The Account screen's entry point: reuses the app's single Repo and shared auth session. */
    constructor(context: Context) : this(Repo.get(context), AuthClient(context), PrefsCursor(context))

    suspend fun syncNow(): Result<SyncReport> = try {
        Result.success(withContext(Dispatchers.IO) { round() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(if (e is AuthException) e else AuthException("io_error", e.message ?: "network"))
    }

    private suspend fun round(): SyncReport {
        val local = repo.allShifts()
        val known = HashMap<String, Shift>(local.size)
        local.forEach { known[it.id] = it }

        // The server caps one push at 500 shifts (too_many_shifts), tombstones included.
        val applied = ArrayList<String>()
        val conflicts = ArrayList<String>()
        val batches = if (local.isEmpty()) listOf(emptyList()) else local.chunked(PUSH_SHIFTS)
        batches.forEachIndexed { i, batch ->
            val push = JSONObject(auth.call("PUT", "/sync", pushBody(batch, withDocs = i == 0)))
            push.optJSONArray("applied")?.strings()?.let(applied::addAll)
            push.optJSONArray("conflicts")?.strings()?.let(conflicts::addAll)
        }

        // A conflict means the server holds a newer row it may already have sent us earlier: replay
        // from scratch so the merge can see it (rows older than ours are skipped anyway).
        var since = if (conflicts.isEmpty()) cursor.load() else 0L
        var pulled = 0
        for (page in 0 until MAX_PAGES) {
            val res = JSONObject(auth.call("GET", "/sync?since=$since"))
            val rows = res.optJSONArray("shifts") ?: JSONArray()
            val server = (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.toShift() }
            val write = mergeRows(known, server)
            if (write.isNotEmpty()) {
                if (!repo.saveShifts(write)) throw AuthException("io_error", "local save failed")
                write.forEach { known[it.id] = it }
            }
            if (!pullDocs(res)) throw AuthException("io_error", "local save failed")
            pulled += server.size
            since = res.optLong("next", since)
            cursor.save(since) // rows are on disk by now, so the page cannot be skipped
            if (rows.length() < PAGE) break
        }
        return SyncReport(local.size, applied.size, conflicts.size, pulled)
    }

    /**
     * Documents ride with the shifts; an unstamped one would fail the server's clock check.
     * Shortcut: both are re-sent every sync (a tie is cheap on the server); add a last-pushed
     * stamp only if that churn ever matters.
     */
    private fun pushBody(shifts: List<Shift>, withDocs: Boolean): JSONObject {
        val body = JSONObject().put("shifts", JSONArray(shifts.map { it.toWire() }))
        if (!withDocs) return body
        val settings = repo.settings.value
        if (settings.updatedAt > 0) {
            body.put(
                "settings",
                JSONObject().put("payload", settings.toJson()).put("updatedAt", settings.updatedAt),
            )
        }
        val additions = repo.allAdditions().filterValues { it.updatedAt > 0 }
        if (additions.isNotEmpty()) {
            body.put(
                "additions",
                JSONArray(
                    additions.map { (month, doc) ->
                        JSONObject()
                            .put("month", month.toString())
                            .put("payload", doc.toJson())
                            .put("updatedAt", doc.updatedAt)
                    }
                ),
            )
        }
        return body
    }

    /** Whole-document last-write-wins: a server document only lands when its stamp is newer. */
    private fun pullDocs(res: JSONObject): Boolean {
        res.optJSONObject("settings")?.let { doc ->
            val stamp = doc.optLong("updatedAt")
            val payload = doc.optJSONObject("payload")
            if (payload != null && stamp > repo.settings.value.updatedAt) {
                if (!repo.saveSettings(payload.toSettings().copy(updatedAt = stamp))) return false
            }
        }
        val docs = res.optJSONArray("additions") ?: return true
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val month = runCatching { YearMonth.parse(doc.optString("month")) }.getOrNull() ?: continue
            val stamp = doc.optLong("updatedAt")
            val payload = doc.optJSONObject("payload") ?: continue
            if (stamp > repo.additionsFor(month).updatedAt) {
                if (!repo.saveAdditions(month, payload.toMonthAdditions().copy(updatedAt = stamp))) return false
            }
        }
        return true
    }

    private companion object {
        const val PAGE = 500
        const val PUSH_SHIFTS = 500 // server MAX_SHIFTS in server/src/sync/handlers.rs
        const val MAX_PAGES = 50
    }
}

/** Contract rule: a strictly newer server row wins; a tie keeps the local row. */
internal fun mergeRows(local: Map<String, Shift>, server: List<Shift>): List<Shift> =
    server.filter { (local[it.id]?.updatedAt ?: -1L) < it.updatedAt }

internal fun Shift.toWire(): JSONObject = JSONObject()
    .put("id", id)
    .put("date", date.toString())
    .put("startMin", startMin)
    .put("endMin", endMin)
    .put("breakMin", breakMin)
    .put("paidBreak", paidBreak)
    .put("planned", planned)
    .put("note", note)
    .put("updatedAt", updatedAt)
    .put("deleted", deleted)

internal fun JSONObject.toShift(): Shift? = runCatching {
    Shift(
        id = getString("id"),
        date = LocalDate.parse(getString("date")),
        startMin = getInt("startMin"),
        endMin = getInt("endMin"),
        breakMin = optInt("breakMin"),
        paidBreak = optBoolean("paidBreak", true),
        planned = optBoolean("planned"),
        note = optString("note"),
        updatedAt = optLong("updatedAt"),
        deleted = optBoolean("deleted"),
    )
}.getOrNull()

private fun JSONArray?.strings(): Set<String> =
    if (this == null) emptySet()
    else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotEmpty) }.toSet()
