package pl.godzinywyplaty.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import pl.godzinywyplaty.core.Settings

/**
 * A settings edit expressed against the latest known snapshot: `{ it.copy(...) }`.
 * Field edits compose even while an earlier write is still in flight, so a snapshot built from
 * an older composition can never revert an edit that was already accepted.
 */
typealias SettingsEdit = (Settings) -> Settings

/**
 * Pure single-writer state for settings snapshots (no coroutines/Android, JVM-testable):
 * edits fold into the latest pending snapshot, snapshots are handed out one at a time, and a
 * failed write rolls back uncommitted edits unless a newer edit arrived meanwhile.
 */
internal class SettingsQueue(
    initial: Settings,
    private val current: () -> Settings = { initial },
) {
    private val lock = Any()
    private var saved: Settings = initial
    private var latest: Settings = initial
    private var inFlight: Settings? = null
    private var version = 0L
    private var takenVersion = 0L
    private var dirty = false

    /** Fold [edit] into the latest snapshot; true when the writer should wake up. */
    fun submit(edit: SettingsEdit): Boolean = synchronized(lock) {
        if (inFlight == null && !dirty) {
            // Idle: pick up anything written meanwhile (sync pull, another store writer).
            val base = current()
            saved = base
            latest = base
        }
        latest = edit(latest)
        version++
        dirty = true
        true
    }

    /** Next snapshot to write, or null when everything submitted has been written. */
    fun take(): Settings? = synchronized(lock) {
        if (!dirty) return null
        dirty = false
        takenVersion = version
        inFlight = latest
        latest
    }

    /** Record the outcome of the write handed out by [take]; returns the snapshot to publish. */
    fun complete(ok: Boolean): Settings? = synchronized(lock) {
        val written = inFlight ?: return null
        inFlight = null
        if (ok) {
            saved = written
            written
        } else {
            // Keep a newer edit made during the failed write; otherwise drop uncommitted edits
            // so the next edit composes on the last snapshot that reached disk.
            if (version == takenVersion) latest = saved
            null
        }
    }
}

/**
 * Serialized latest-wins settings writer.
 *
 * [submit] applies the edit synchronously on the caller's thread and signals one worker
 * coroutine; the worker drains a conflated channel and calls [save] one at a time, so writes
 * cannot reorder and intermediate snapshots collapse into the latest. [onSaved] runs only after
 * [save] returned true (the repository flow is likewise published by [save], never optimistically).
 */
internal class SettingsWriter(
    initial: Settings,
    private val scope: CoroutineScope,
    private val save: (Settings) -> Boolean,
    private val current: () -> Settings = { initial },
    private val onSaved: (Settings) -> Unit = {},
) {
    private val queue = SettingsQueue(initial, current)
    private val signal = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (wake in signal) {
                while (true) {
                    val next = queue.take() ?: break
                    val ok = runCatching { save(next) }.getOrDefault(false)
                    val published = queue.complete(ok)
                    if (published != null) onSaved(published)
                }
            }
        }
    }

    /** Queue [edit] for the single writer without blocking the UI thread. */
    fun submit(edit: SettingsEdit) {
        queue.submit(edit)
        signal.trySend(Unit)
    }
}
