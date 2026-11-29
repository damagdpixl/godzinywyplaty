package pl.godzinywyplaty.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.NamedAmount
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.data.Repository
import pl.godzinywyplaty.data.docStamp
import java.time.YearMonth

class SyncEngineTest {

    private class MemoryCursor(var value: Long = 0) : CursorStore {
        override fun load(): Long = value
        override fun save(seq: Long) {
            value = seq
        }
    }

    /** Mirrors Repo's contract: upsert by id, tombstones stay on disk, the live flow hides them. */
    private class FakeRepo(
        initial: List<Shift> = emptyList(),
        settings: Settings = Settings(),
        additions: Map<YearMonth, MonthAdditions> = emptyMap(),
    ) : Repository {
        private var all = initial
        private val _shifts = MutableStateFlow(initial.filterNot { it.deleted })
        private val _settings = MutableStateFlow(settings)
        private val docs = HashMap(additions)

        override val shifts: StateFlow<List<Shift>> = _shifts
        override val settings: StateFlow<Settings> = _settings

        override fun allShifts(): List<Shift> = all

        override fun additionsFor(month: YearMonth): MonthAdditions = docs[month] ?: MonthAdditions()

        override fun allAdditions(): Map<YearMonth, MonthAdditions> = docs.toMap()

        override fun saveAdditions(month: YearMonth, additions: MonthAdditions) {
            val current = docs[month] ?: MonthAdditions()
            docs[month] = additions.copy(
                updatedAt = docStamp(additions.updatedAt, current.updatedAt, System.currentTimeMillis()),
            )
        }

        override fun saveShift(shift: Shift) = Unit

        override fun saveShifts(shifts: List<Shift>) {
            val byId = LinkedHashMap<String, Shift>()
            all.forEach { byId[it.id] = it }
            shifts.forEach { byId[it.id] = it }
            all = byId.values.toList()
            _shifts.value = all.filterNot { it.deleted }
        }

        override fun deleteShift(id: String) = Unit

        override fun saveSettings(settings: Settings) {
            _settings.value = settings.copy(
                updatedAt = docStamp(settings.updatedAt, _settings.value.updatedAt, System.currentTimeMillis()),
            )
        }
    }

    private suspend fun engineFor(repo: FakeRepo, wire: Wire, cursor: MemoryCursor = MemoryCursor()): SyncEngine {
        val auth = authOn(wire)
        auth.login("a@b.pl", "password1234", "Pixel").getOrThrow()
        return SyncEngine(repo, auth, cursor)
    }

    @Test
    fun tombstoneFromPullRemovesShift() = runBlocking {
        val repo = FakeRepo(listOf(shift("a", updatedAt = 100)))
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":["a"],"conflicts":[],"serverTime":1}""")
            else HttpResult(200, """{"serverTime":2,"next":7,"shifts":[${row("a", 200, deleted = true)}]}""")
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertTrue(repo.shifts.value.isEmpty())
        assertTrue(repo.allShifts().single().deleted)
        assertTrue(wire.calls[1].startsWith("PUT")) // push first, then pull
    }

    @Test
    fun staleServerRowIsIgnored() = runBlocking {
        val repo = FakeRepo(listOf(shift("a", updatedAt = 300)))
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":["a"],"conflicts":[],"serverTime":1}""")
            else HttpResult(200, """{"serverTime":2,"next":7,"shifts":[${row("a", 200)}]}""")
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertEquals(300L, repo.allShifts().single().updatedAt)
        assertEquals(1, repo.shifts.value.size)
    }

    @Test
    fun equalTimestampKeepsLocalRow() = runBlocking {
        val repo = FakeRepo(listOf(shift("a", updatedAt = 300)))
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":[],"conflicts":["a"],"serverTime":1}""")
            else HttpResult(200, """{"serverTime":2,"next":7,"shifts":[${row("a", 300, deleted = true)}]}""")
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertFalse(repo.allShifts().single().deleted)
        assertEquals(1, repo.shifts.value.size)
    }

    @Test
    fun cursorPersistsAcrossSyncs() = runBlocking {
        val repo = FakeRepo(listOf(shift("a", updatedAt = 100)))
        val cursor = MemoryCursor()
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":["a"],"conflicts":[],"serverTime":1}""")
            else HttpResult(200, """{"serverTime":2,"next":418,"shifts":[]}""")
        }
        val engine = engineFor(repo, wire, cursor)

        engine.syncNow().getOrThrow()
        assertEquals(418L, cursor.value)

        engine.syncNow().getOrThrow()
        assertTrue(wire.calls.any { it == "GET http://test/sync?since=418" })
    }

    @Test
    fun failedPushKeepsLocalRowsAndCursor() = runBlocking {
        val repo = FakeRepo(listOf(shift("a", updatedAt = 100)))
        val cursor = MemoryCursor(5)
        val wire = syncWire { _, _ -> HttpResult(500, """{"error":"server_error"}""") }
        val engine = engineFor(repo, wire, cursor)

        val res = engine.syncNow()

        assertTrue(res.isFailure)
        assertEquals("server_error", (res.exceptionOrNull() as AuthException).code)
        assertEquals(listOf("a"), repo.allShifts().map { it.id })
        assertEquals(5L, cursor.value)
        assertFalse(wire.calls.any { it.startsWith("GET") }) // no pull before the push lands
    }

    @Test
    fun newerServerSettingsWin() = runBlocking {
        val repo = FakeRepo(settings = Settings(rate = "30.00", updatedAt = 100))
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":[],"conflicts":[],"serverTime":1}""")
            else HttpResult(
                200,
                """{"serverTime":2,"next":7,"shifts":[],""" +
                    """"settings":{"payload":{"rate":"32.00"},"updatedAt":200}}""",
            )
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertEquals("32.00", repo.settings.value.rate)
        assertEquals(200L, repo.settings.value.updatedAt)
    }

    @Test
    fun olderServerSettingsAreIgnored() = runBlocking {
        val repo = FakeRepo(settings = Settings(rate = "30.00", updatedAt = 300))
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":[],"conflicts":[],"serverTime":1}""")
            else HttpResult(
                200,
                """{"serverTime":2,"next":7,"shifts":[],""" +
                    """"settings":{"payload":{"rate":"32.00"},"updatedAt":200}}""",
            )
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertEquals("30.00", repo.settings.value.rate)
        assertEquals(300L, repo.settings.value.updatedAt)
    }

    @Test
    fun additionsMergePerMonth() = runBlocking {
        val november = YearMonth.of(2026, 11)
        val december = YearMonth.of(2026, 12)
        val repo = FakeRepo(
            additions = mapOf(
                november to MonthAdditions(bonuses = listOf(NamedAmount("local", "100")), updatedAt = 300),
                december to MonthAdditions(bonuses = listOf(NamedAmount("local", "100")), updatedAt = 100),
            ),
        )
        val wire = syncWire { method, _ ->
            if (method == "PUT") HttpResult(200, """{"applied":[],"conflicts":[],"serverTime":1}""")
            else HttpResult(
                200,
                """{"serverTime":2,"next":7,"shifts":[],"additions":[""" +
                    """{"month":"2026-11","payload":{"bonuses":[{"name":"old","amount":"1"}]},"updatedAt":100},""" +
                    """{"month":"2026-12","payload":{"bonuses":[{"name":"new","amount":"1"}]},"updatedAt":200}]}""",
            )
        }
        engineFor(repo, wire).syncNow().getOrThrow()

        assertEquals("local", repo.additionsFor(november).bonuses.single().name)
        assertEquals(300L, repo.additionsFor(november).updatedAt)
        assertEquals("new", repo.additionsFor(december).bonuses.single().name)
        assertEquals(200L, repo.additionsFor(december).updatedAt)
    }
}
