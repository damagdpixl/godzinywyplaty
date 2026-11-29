package pl.godzinywyplaty.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.godzinywyplaty.core.Shift
import java.io.File
import java.time.LocalDate

class ShiftStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun missingFileLoadsEmpty() {
        assertTrue(ShiftStore(File(tmp.root, "shifts.json")).load().isEmpty())
    }

    /** Council non-negotiable: a parse error must never become an empty list the next save makes permanent. */
    @Test
    fun corruptFileIsQuarantinedInsteadOfEmptied() {
        val file = tmp.newFile("shifts.json").apply { writeText("[{oops") }
        val store = ShiftStore(file)

        assertTrue(store.load().isEmpty())
        assertFalse(file.exists())
        assertEquals("[{oops", File(tmp.root, "shifts.json.bad").readText())

        val saved = shift(updatedAt = 1, deleted = true)
        assertTrue(store.save(listOf(saved)))
        assertEquals("[{oops", File(tmp.root, "shifts.json.bad").readText()) // the bad copy survives
        assertEquals(listOf(saved), store.load())
    }

    @Test
    fun tombstoneAndStampRoundTrip() {
        val file = File(tmp.root, "shifts.json")
        val store = ShiftStore(file)
        val saved = shift(updatedAt = 1765000000000, deleted = true)

        assertTrue(store.save(listOf(saved)))
        assertEquals(listOf(saved), store.load())
    }

    @Test
    fun rowsWithoutStampsStillLoad() {
        val file = tmp.newFile("shifts.json")
        file.writeText("""[{"id":"old","date":"2026-12-07","startMin":360,"endMin":840}]""")

        val shift = ShiftStore(file).load().single()
        assertEquals("old", shift.id)
        assertEquals(0L, shift.updatedAt)
        assertFalse(shift.deleted)
    }

    private fun shift(updatedAt: Long, deleted: Boolean = false) = Shift(
        id = "a",
        date = LocalDate.of(2026, 12, 7),
        startMin = 360,
        endMin = 840,
        updatedAt = updatedAt,
        deleted = deleted,
    )
}
