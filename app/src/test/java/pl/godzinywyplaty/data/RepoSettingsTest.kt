package pl.godzinywyplaty.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.NamedAmount
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class RepoSettingsTest {

    private class FakePrefs(
        var payload: String? = null,
        var stamp: Long = 0,
        var commitOk: Boolean = true,
    ) : SettingsPrefs {
        override fun payload(): String? = payload
        override fun stamp(): Long = stamp
        override fun seedStamp(stamp: Long) { this.stamp = stamp }
        override fun write(payload: String, stamp: Long): Boolean {
            if (!commitOk) return false
            this.payload = payload
            this.stamp = stamp
            return true
        }
    }

    private fun tempDir(): File = File.createTempFile("repo-test", "").let {
        it.delete()
        it.mkdirs()
        it
    }

    private fun repo(
        dir: File,
        prefs: FakePrefs = FakePrefs(),
        onWrite: () -> Unit = {},
    ): Repo = Repo(
        ShiftStore(File(dir, "shifts.json")),
        SettingsStore(prefs),
        AdditionsBook(File(dir, "additions.json")),
        onWrite,
    )

    @Test
    fun saveSettingsWritesDiskThenFlowAndRefreshesWidget() {
        val dir = tempDir()
        val prefs = FakePrefs()
        var refreshes = 0
        val repo = repo(dir, prefs) { refreshes++ }

        assertTrue(repo.saveSettings(Settings(rate = "40.00", updatedAt = 0)))

        assertEquals("40.00", repo.settings.value.rate)
        assertTrue(repo.settings.value.updatedAt > 0)
        assertEquals(repo.settings.value.updatedAt, prefs.stamp)
        assertEquals("40.00", SettingsStore(prefs).load().rate)
        assertEquals(1, refreshes)
    }

    @Test
    fun pulledNewerStampIsKeptAndLocalEditGetsNow() {
        val dir = tempDir()
        val repo = repo(dir)

        repo.saveSettings(Settings(rate = "40.00", updatedAt = 5000))
        assertEquals(5000L, repo.settings.value.updatedAt)

        repo.saveSettings(Settings(rate = "41.00", updatedAt = 5000))
        assertTrue(repo.settings.value.updatedAt > 5000)
    }

    @Test
    fun failedSettingsCommitLeavesFlowUntouchedAndSkipsWidgetRefresh() {
        val dir = tempDir()
        val repo = repo(dir, FakePrefs(commitOk = false)) { error("must not refresh") }
        val before = repo.settings.value

        assertFalse(repo.saveSettings(Settings(rate = "40.00")))

        assertEquals(before, repo.settings.value)
    }

    @Test
    fun shiftWritesRefreshWidgetOnlyWhenTheyReachDisk() {
        val dir = tempDir()
        var refreshes = 0
        val repo = repo(dir) { refreshes++ }

        repo.saveShift(Shift(id = "s1", date = LocalDate.of(2026, 12, 1), startMin = 360, endMin = 840))
        assertEquals(1, refreshes)
        assertEquals(1, repo.shifts.value.size)

        repo.deleteShift("s1")
        assertEquals(2, refreshes)
        assertTrue(repo.shifts.value.isEmpty())
    }

    @Test
    fun saveAdditionsRefreshesWidgetAndPublishesDocs() {
        val dir = tempDir()
        var refreshes = 0
        val repo = repo(dir) { refreshes++ }
        val month = YearMonth.of(2026, 12)

        assertTrue(repo.saveAdditions(month, MonthAdditions(bonuses = listOf(NamedAmount("bonus", "100.00")))))

        assertEquals(1, refreshes)
        assertEquals("bonus", repo.additions.value.getValue("2026-12").bonuses.single().name)
    }

    @Test
    fun failingWidgetHookNeverFailsASaveThatReachedDisk() {
        val dir = tempDir()
        val repo = repo(dir) { error("launcher gone") }

        assertTrue(repo.saveSettings(Settings(rate = "40.00")))
        assertEquals("40.00", repo.settings.value.rate)
    }
}
