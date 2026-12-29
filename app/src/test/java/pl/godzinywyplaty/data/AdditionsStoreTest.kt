package pl.godzinywyplaty.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.MonthAdditions
import java.io.File

class AdditionsStoreTest {

    @Test
    fun unstampedDocumentGetsStampedAndPersisted() {
        val file = File.createTempFile("additions", ".json")
        file.writeText("""{"2026-12":{"bonuses":[{"name":"a","amount":"1"}]}}""")

        val docs = loadAdditions(file)

        val stamp = docs.getValue("2026-12").updatedAt
        assertTrue(stamp > 0)
        assertEquals(stamp, JSONObject(file.readText()).getJSONObject("2026-12").getLong("updatedAt"))
        file.delete()
    }

    @Test
    fun stampedDocumentKeepsItsStamp() {
        val file = File.createTempFile("additions", ".json")
        file.writeText("""{"2026-12":{"bonuses":[],"updatedAt":123}}""")

        assertEquals(123L, loadAdditions(file).getValue("2026-12").updatedAt)
        file.delete()
    }

    @Test
    fun corruptAdditionsFileIsQuarantined() {
        val file = File.createTempFile("additions", ".json")
        file.writeText("{not json")
        val bad = File(file.parentFile, file.name + ".bad")
        bad.delete()

        try {
            val docs = loadAdditions(file)

            assertTrue(docs.isEmpty())
            assertTrue(!file.exists())
            assertEquals("{not json", bad.readText())

            assertTrue(writeAdditions(file, mapOf("2026-12" to MonthAdditions())))
            assertTrue(bad.exists())
            assertEquals("{not json", bad.readText())
        } finally {
            file.delete()
            bad.delete()
        }
    }
}
