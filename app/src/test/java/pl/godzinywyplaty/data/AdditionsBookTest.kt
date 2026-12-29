package pl.godzinywyplaty.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.NamedAmount
import java.io.File
import java.time.YearMonth

class AdditionsBookTest {

    @Test
    fun saveEmitsNewDocs() {
        val file = File.createTempFile("additions-book", ".json")
        file.delete() // a missing file starts as an empty book
        try {
            val book = AdditionsBook(file)
            assertTrue(book.docs.value.isEmpty())
            val month = YearMonth.of(2026, 12)

            assertTrue(book.save(month, MonthAdditions(bonuses = listOf(NamedAmount("a", "1")), updatedAt = 0)))
            val first = book.docs.value.getValue("2026-12")
            assertEquals("a", first.bonuses.single().name)
            assertTrue(first.updatedAt > 0)
            assertTrue(JSONObject(file.readText()).has("2026-12"))

            val newer = first.updatedAt + 1000
            assertTrue(book.save(month, MonthAdditions(bonuses = listOf(NamedAmount("b", "2")), updatedAt = newer)))
            val second = book.docs.value.getValue("2026-12")
            assertEquals("b", second.bonuses.single().name)
            assertEquals(newer, second.updatedAt)
            assertEquals(newer, JSONObject(file.readText()).getJSONObject("2026-12").getLong("updatedAt"))
        } finally {
            file.delete()
            File(file.parentFile, file.name + ".bad").delete()
        }
    }
}
