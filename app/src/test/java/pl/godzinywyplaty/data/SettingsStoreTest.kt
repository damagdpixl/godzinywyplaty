package pl.godzinywyplaty.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.Settings
import java.time.LocalDate

class SettingsStoreTest {

    private class FakePrefs(
        var payload: String? = null,
        var stamp: Long = 0,
        var commitOk: Boolean = true,
    ) : SettingsPrefs {
        var seedCalls = 0
        var writeCalls = 0

        override fun payload(): String? = payload
        override fun stamp(): Long = stamp

        override fun seedStamp(stamp: Long) {
            seedCalls++
            this.stamp = stamp
        }

        override fun write(payload: String, stamp: Long): Boolean {
            writeCalls++
            if (!commitOk) return false
            this.payload = payload
            this.stamp = stamp
            return true
        }
    }

    @Test
    fun missingPayloadFallsBackToDefaults() {
        assertEquals(Settings(), SettingsStore(FakePrefs()).load())
    }

    @Test
    fun saveRoundTripsEveryFieldAndKeepsStampOutOfPayload() {
        val prefs = FakePrefs()
        val store = SettingsStore(prefs)
        val s = Settings(
            rate = "40.00",
            minimumRate = "28.00",
            nightBase = "own",
            nightPercent = "25",
            nightFromMin = 1260,
            nightToMin = 300,
            overtimeDayPercent = "60",
            overtimeNightPercent = "120",
            sundayPercent = "110",
            holidayPercent = "130",
            saturdayFlat = "300.00",
            breakMinutes = 20,
            breakPaid = false,
            ppkPercent = "3",
            pitUnder26 = false,
            pitRate = "12",
            pitRelief = "350.00",
            multisport = "120.00",
            holidays = setOf(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26)),
            reduceMotion = true,
            appLanguage = "en",
            themeMode = "dark",
            updatedAt = 1234L,
        )

        assertTrue(store.save(s))
        assertEquals(1, prefs.writeCalls)
        assertEquals(1234L, prefs.stamp)
        assertFalse(prefs.payload.orEmpty().contains("updatedAt"))
        assertEquals(s, store.load())
    }

    @Test
    fun missingKeysUseDefaultsAndUnknownKeysAreIgnored() {
        val prefs = FakePrefs(payload = """{"rate":"40.00","mystery":1}""", stamp = 77)
        val loaded = SettingsStore(prefs).load()
        assertEquals("40.00", loaded.rate)
        assertEquals(Settings().nightPercent, loaded.nightPercent)
        assertEquals(77L, loaded.updatedAt)
    }

    @Test
    fun legacyAliasesStillLoad() {
        val prefs = FakePrefs(
            payload = """{"overtimeFirst2hPercent":"60","overtimeBeyondPercent":"120"}""",
            stamp = 5,
        )
        val loaded = SettingsStore(prefs).load()
        assertEquals("60", loaded.overtimeDayPercent)
        assertEquals("120", loaded.overtimeNightPercent)
    }

    @Test
    fun unstampedPayloadGetsSeededOnceOnLoad() {
        val prefs = FakePrefs(payload = """{"rate":"33.00"}""", stamp = 0)
        val loaded = SettingsStore(prefs).load()
        assertEquals("33.00", loaded.rate)
        assertEquals(1, prefs.seedCalls)
        assertTrue(loaded.updatedAt > 0)
        assertTrue(prefs.stamp > 0)
    }

    @Test
    fun corruptPayloadFallsBackToDefaults() {
        val prefs = FakePrefs(payload = "{not json", stamp = 9)
        assertEquals(Settings(), SettingsStore(prefs).load())
    }

    @Test
    fun failedCommitReturnsFalseAndLeavesStoredBlob() {
        val prefs = FakePrefs(payload = """{"rate":"31.50"}""", stamp = 10, commitOk = false)
        assertFalse(SettingsStore(prefs).save(Settings(rate = "40.00", updatedAt = 20)))
        assertEquals("""{"rate":"31.50"}""", prefs.payload)
        assertEquals(10L, prefs.stamp)
    }
}
