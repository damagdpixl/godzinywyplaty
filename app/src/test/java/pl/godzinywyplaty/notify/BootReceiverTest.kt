package pl.godzinywyplaty.notify

import org.junit.Assert.assertEquals
import org.junit.Test

class BootReceiverTest {

    @Test
    fun bootRearmsAlarmsThenRepaintsTheWidget() {
        val calls = mutableListOf<String>()

        rearmAfterBoot(
            ensureReminder = { calls += "reminder" },
            scheduleMidnight = { calls += "midnight" },
            refreshWidget = { calls += "refresh" },
        )

        assertEquals(listOf("reminder", "midnight", "refresh"), calls)
    }
}
