package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Facts
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class RemindersTest {
    @Test
    fun `tells a video only once it has begun`() {
        val start = 100 * DAY
        val reminder = Reminder("a", "Old", "C", start)
        fun facts(planned: Long?) = Result.success(Facts("New", "", "", 0, null, false, planned))
        fun waits(planned: Long, at: Long) = reminder.copy(title = "New", start = planned, at = at)
        val told = reminder.copy(title = "New", at = null)
        val cases = listOf(
            Triple("begun", facts(null) to start, told),
            Triple("told after a restart", facts(null) to start + 5 * HOUR, told),
            Triple("no answer", Result.failure<Facts?>(IOException()) to start, reminder.copy(at = null)),
            Triple("cancelled", Result.success(null) to start, null),
            Triple("moved", facts(start + DAY) to start, waits(start + DAY, start + DAY)),
            Triple("late", facts(start) to start, waits(start, start + MINUTE)),
            Triple("later", facts(start) to start + 10 * MINUTE, waits(start, start + 20 * MINUTE)),
            Triple("much later", facts(start) to start + 5 * HOUR, waits(start, start + 6 * HOUR)),
            Triple("never", facts(start) to start + DAY + 1, null),
        )
        for ((case, asked, after) in cases) assertEquals(after, reminder.asked(asked.first, asked.second), case)
        // Begun late, so its plan is no longer when it started.
        assertEquals(told.copy(start = start + HOUR), reminder.copy(at = start + HOUR).asked(facts(null), start + HOUR))
    }
}
