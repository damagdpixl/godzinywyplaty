package pl.godzinywyplaty.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MonthRequestTest {

    private fun segmentMinutes(days: JSONArray): Int {
        var sum = 0
        for (i in 0 until days.length()) {
            val segments = days.getJSONObject(i).getJSONArray("segments")
            for (j in 0 until segments.length()) {
                val seg = segments.getJSONObject(j)
                sum += seg.getInt("endMin") - seg.getInt("startMin")
            }
        }
        return sum
    }

    @Test
    fun nightBaseOwnIsSentAsRate() {
        fun wireBase(base: String): String =
            JSONObject(MonthRequest.build(2026, 12, emptyList(), Settings(nightBase = base)))
                .getJSONObject("settings")
                .getString("nightBase")

        assertEquals("rate", wireBase("own"))
        assertEquals("minimum", wireBase("minimum"))
        assertEquals("rate", wireBase("rate"))
    }

    @Test
    fun twoShiftsOnOneDateShareOneDayEntry() {
        val monday = LocalDate.of(2026, 12, 7)
        val shifts = listOf(
            Shift(id = "morning", date = monday, startMin = 360, endMin = 840, breakMin = 0),
            Shift(id = "evening", date = monday, startMin = 1020, endMin = 1260, breakMin = 0),
        )

        val days = JSONObject(MonthRequest.build(2026, 12, shifts, Settings())).getJSONArray("days")

        assertEquals(1, days.length())
        val day = days.getJSONObject(0)
        assertEquals("2026-12-07", day.getString("date"))
        assertEquals(1, day.getInt("dow")) // Monday
        assertEquals(2, day.getJSONArray("segments").length())
        assertEquals(720, segmentMinutes(days))

        val withNextDay = shifts + Shift(
            id = "tuesday", date = LocalDate.of(2026, 12, 8), startMin = 360, endMin = 600, breakMin = 0,
        )
        val twoDays = JSONObject(MonthRequest.build(2026, 12, withNextDay, Settings())).getJSONArray("days")
        assertEquals(2, twoDays.length())
        assertEquals("2026-12-07", twoDays.getJSONObject(0).getString("date"))
        assertEquals("2026-12-08", twoDays.getJSONObject(1).getString("date"))
    }

    @Test
    fun unpaidBreakSpillsIntoEarlierSegment() {
        val shift = Shift(
            id = "late",
            date = LocalDate.of(2026, 12, 7),
            startMin = 1320, // 22:00
            endMin = 10,     // 00:10 next day
            breakMin = 30,
            paidBreak = false,
        )

        val days = JSONObject(MonthRequest.build(2026, 12, listOf(shift), Settings())).getJSONArray("days")

        assertEquals(1, days.length())
        val day = days.getJSONObject(0)
        assertEquals("2026-12-07", day.getString("date"))
        val segments = day.getJSONArray("segments")
        assertEquals(1, segments.length())
        assertEquals(1320, segments.getJSONObject(0).getInt("startMin"))
        assertEquals(1420, segments.getJSONObject(0).getInt("endMin"))
        assertEquals(100, segmentMinutes(days))
    }

    @Test
    fun mergedDaySegmentsAreSortedByStartTime() {
        val monday = LocalDate.of(2026, 12, 7)
        val tuesday = LocalDate.of(2026, 12, 8)
        val shifts = listOf(
            // caller order is not chronological
            Shift(id = "evening", date = monday, startMin = 1020, endMin = 1260, breakMin = 0),
            Shift(id = "morning", date = monday, startMin = 360, endMin = 840, breakMin = 0),
            // overnight tail [0..180] on Tuesday merges with Tuesday's own [0..60] shift
            Shift(id = "night", date = monday, startMin = 1320, endMin = 180, breakMin = 0),
            Shift(id = "early", date = tuesday, startMin = 0, endMin = 60, breakMin = 0),
        )

        val days = JSONObject(MonthRequest.build(2026, 12, shifts, Settings())).getJSONArray("days")
        val byDate = (0 until days.length()).map { days.getJSONObject(it) }.associateBy { it.getString("date") }
        fun segments(date: String): List<Pair<Int, Int>> {
            val arr = byDate.getValue(date).getJSONArray("segments")
            return (0 until arr.length()).map {
                arr.getJSONObject(it).getInt("startMin") to arr.getJSONObject(it).getInt("endMin")
            }
        }

        assertEquals(setOf("2026-12-07", "2026-12-08"), byDate.keys)
        assertEquals(listOf(360 to 840, 1020 to 1260, 1320 to 1440), segments("2026-12-07"))
        assertEquals(listOf(0 to 60, 0 to 180), segments("2026-12-08"))
        assertEquals(480 + 240 + 120 + 180 + 60, segmentMinutes(days))
    }
}
