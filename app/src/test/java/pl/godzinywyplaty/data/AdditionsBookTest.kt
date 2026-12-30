package pl.godzinywyplaty.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.NamedAmount
import java.io.File
import java.time.YearMonth
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    @Test
    fun concurrentSavesOfDifferentMonthsAllSurvive() {
        val file = File.createTempFile("additions-book", ".json")
        file.delete() // a missing file starts as an empty book
        val expected = (0 until 8).map { YearMonth.of(2026, 1).plusMonths(it.toLong()) }
        try {
            val book = AdditionsBook(file)
            val start = CountDownLatch(1)
            val done = CountDownLatch(expected.size)
            val errors = ConcurrentLinkedQueue<Throwable>()
            expected.forEachIndexed { i, month ->
                Thread {
                    try {
                        start.await(5, TimeUnit.SECONDS)
                        val saved = book.save(
                            month,
                            MonthAdditions(bonuses = listOf(NamedAmount("m$i", "1")), updatedAt = 0),
                        )
                        if (!saved) throw AssertionError("save($month) returned false")
                    } catch (t: Throwable) {
                        errors += t
                    } finally {
                        done.countDown()
                    }
                }.start()
            }
            start.countDown()
            assertTrue(done.await(15, TimeUnit.SECONDS))
            assertTrue(errors.toString(), errors.isEmpty())

            val keys = expected.map { it.toString() }.toSet()
            assertEquals(keys, book.docs.value.keys)
            assertEquals(keys, JSONObject(file.readText()).keys().asSequence().toSet())
        } finally {
            file.delete()
            File(file.parentFile, file.name + ".bad").delete()
        }
    }
}
