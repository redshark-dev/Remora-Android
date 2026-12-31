package io.github.redshark_dev.remora

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class AnnouncedTest {
    @Test
    fun `tells the start in the zone of the phone, the further away the coarser`() {
        val vienna = ZoneId.of("Europe/Vienna")
        fun millis(at: String) = ZonedDateTime.parse("$at:00Z").toInstant().toEpochMilli()
        fun told(start: String, wholeDay: Boolean = true) = announced(millis(start), millis("2026-12-31T16:00"), vienna, wholeDay)
        assertEquals(Announced("Today 20:00", "today", "20:00"), told("2026-12-31T19:00"))
        assertEquals(Announced("Today 8:00 PM", "today", "8:00 PM"), told("2026-12-31T19:00", wholeDay = false))
        assertEquals(Announced("Fri 00:30", "Friday", "00:30"), told("2026-12-31T23:30"))
        assertEquals(Announced("Wed 18:30", "Wednesday", "18:30"), told("2027-01-06T17:30"))
        assertEquals(Announced("7 Jan", "7 January", "00:30"), told("2027-01-06T23:30"))
        assertEquals(Announced("31 Dec 2027", "31 December 2027", "18:30"), told("2027-12-31T17:30"))
        assertEquals(null, told("2026-12-31T16:00"))
        assertEquals(null, announced(null, 0, vienna, true))
    }
}
