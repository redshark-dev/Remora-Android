package io.github.redshark_dev.remora

import androidx.room.RoomRawQuery
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryTest {
    @Test
    fun `a video is watched within its last part`() {
        // Length and start of the last part, in seconds.
        for ((length, from) in listOf(20L to 18L, 300L to 270L, 900L to 810L, 18_000L to 17_910L)) {
            assertEquals(false, watched(from * 1000 - 1, length), "$length s")
            assertEquals(true, watched(from * 1000, length), "$length s")
            assertEquals(true, watched(length * 1000, length), "$length s")
        }
        assertEquals(false, watched(60_000, 0), "unknown length")
    }

    private fun left(place: Long, watched: Boolean = false) = Left("", place, 300, watched)

    @Test
    fun `goes on where it was left`() {
        val left = left(60_000)
        val cases = listOf(
            Triple(true, false, Start(60_000)),
            Triple(false, false, Start(0)),
            Triple(true, true, Start(60_000, 0)),
            Triple(false, true, Start(0, 60_000)),
        )
        for ((goOn, offer, start) in cases) {
            assertEquals(start, start(left, goOn, offer))
            assertEquals(Start(0), start(null, goOn, offer), "never opened")
            assertEquals(Start(0), start(left(9_999), goOn, offer), "left in the first 10 s")
            assertEquals(Start(0), start(left(60_000, true), goOn, offer), "watched")
        }
        assertEquals(Start(10_000, 0), start(left(10_000), true, true))
    }

    @Test
    fun `marking by hand teaches a channel and taking it back unteaches it`() {
        val past = Past(Opening("ran", "a", "", "A", "", 100, null, null, 0, 100_000, 100_000, true), Opening("begun", "b", "", "B", "", 100, null, null, 0, 40_000, 40_000))
        val known = Learned()
        fun mark(paused: Boolean, now: Long, vararg videos: Kept) = mark(videos.toList(), past, known, paused, now)
        val (a, b, c, live) = listOf("a" to null, "b" to null, "c" to "C", "live" to "L").map { (id, channel) -> Kept(id, "", "", "", if (id == "live") 0 else 100, null, 0, channelId = channel) }
        fun good(now: Long) = known.all().associate { it.channel to it.at(now).good }

        mark(false, 0, a, b, c, live)
        assertEquals(setOf("a", "b", "c", "live"), past.watched().toSet())
        assertEquals(mapOf("B" to 1.0, "C" to 1.0, "L" to 1.0), good(0), "a was watched already")
        assertEquals(100_000, past.rows.single { it.video == "c" }.place)

        // Also while paused, and after a part of it has faded.
        mark(true, 60 * DAY, a, b, c, live)
        assertEquals(listOf(Triple("ran", 0L, false), Triple("begun", 40_000L, false)), past.rows.map { Triple(it.id, it.place, it.watched) })
        assertEquals(mapOf("B" to 0.0, "C" to 0.0, "L" to 0.0), good(60 * DAY))

        mark(true, 0, c)
        assertEquals(listOf("c"), past.watched())
        mark(false, 0, c)
        assertEquals(mapOf("B" to 0.0, "C" to 0.0, "L" to 0.0), good(0), "what was marked while paused taught nothing")
    }

    @Test
    fun `an opening that started by itself counts half until somebody touches the phone`() {
        val known = Learned()
        val new = Opening("1", "a", "", "A", "", 100, null, null, 0, alone = true)
        val past = Past(new)
        fun go(before: Opening?, after: Opening) = after.also { learn(before, it, past, known, 0, ZoneOffset.UTC) }
        fun taught() = known.of("A")!!.let { it.good to it.bad }

        val begun = go(null, new)
        assertEquals(0.0 to 0.5, taught())
        val half = go(begun, begun.copy(played = 50_000))
        assertEquals(0.25 to 0.25, taught())
        val touched = go(half, half.copy(alone = false))
        assertEquals(0.5 to 0.5, taught())
        go(touched, touched.copy(played = 100_000))
        assertEquals(1.0 to 0.0, taught())
        go(null, new.copy(channel = "live", seconds = 0))
        assertEquals(null, known.of("live"))
    }

    @Test
    fun `a channel counts more if somebody comes back on another day`() {
        fun hour(hour: Int) = hour * 3_600_000L
        // When each video was opened, and what they teach together.
        val cases = listOf(
            listOf(20, 21, 22) to 3.0,
            listOf(23, 25, 27) to 3.0,
            listOf(20, 29) to 2.5,
            listOf(20, 44, 45, 68) to 5.0,
        )
        for ((hours, good) in cases) {
            val known = Learned()
            val past = Past()
            for (opening in hours.map { Opening("$it", "$it", "", "A", "", 100, null, null, hour(it)) }) {
                learn(null, opening, past, known, 0, ZoneOffset.UTC)
                val half = opening.copy(played = 50_000)
                learn(opening, half, past, known, 0, ZoneOffset.UTC)
                learn(half, half.copy(played = 100_000), past, known, 0, ZoneOffset.UTC)
                past.add(half.copy(played = 100_000))
            }
            assertEquals(good, known.of("A")!!.good, "$hours")
        }
    }

    private fun row(id: String, opened: Long) = Opening(id, "", "", "", "", 0, null, null, opened)

    @Test
    fun `removed openings keep their place as far as the loaded ones reach`() {
        val loaded = listOf(row("a", 50), row("c", 30))
        val removed = listOf(row("e", 10), row("b", 40), row("c", 20))
        assertEquals(listOf("a", "b", "c", "e"), loaded.with(removed, false).map { it.id }, "c is stored again")
        assertEquals(listOf("a", "b", "c"), loaded.with(removed, true).map { it.id }, "what lies before e has yet to load")
        assertEquals(listOf("b", "c", "e"), emptyList<Opening>().with(removed, false).map { it.id })
    }

    @Test
    fun `a day starts at midnight where the phone is`() {
        val vienna = ZoneId.of("Europe/Vienna")
        // The clocks change on the 29th.
        val times = listOf("2026-03-29T22:00:00Z", "2026-03-29T21:59:59Z", "2026-03-28T23:00:00Z", "2026-03-28T22:59:59Z", "2025-03-28T12:00:00Z")
        val days = times.map { row(it, Instant.parse(it).toEpochMilli()) }.days(vienna)
        val expected = listOf("2026-03-30" to 1, "2026-03-29" to 2, "2026-03-28" to 1, "2025-03-28" to 1)
        assertEquals(expected.map { (day, count) -> LocalDate.parse(day) to count }, days.map { (day, rows) -> day to rows.size })
    }

    @Test
    fun `signs that LIKE knows are searched as they are`() {
        assertEquals("""%100\%\_\\%""", containing("""100%_\"""))
    }

    private class Past(vararg opened: Opening) : History {
        val rows = opened.toMutableList()
        override fun opening(id: String) = rows.find { it.id == id }
        override fun watched() = rows.filter { it.watched }.map { it.video }.distinct()
        override fun opened() = error("")
        override fun channel(video: String) = rows.find { it.video == video }?.channel
        override fun unwatch(video: String) = rows.replaceAll { if (it.video == video && it.watched) it.copy(watched = false, place = 0) else it }
        override fun add(opening: Opening) {
            rows += opening
        }
        override fun remove(id: String) {
            rows.removeAll { it.id == id }
        }
        override fun clear() = rows.clear()
        override fun openings(query: RoomRawQuery) = error("")
        override fun seen() = error("")
        override fun halfSeen(channel: String, id: String) =
            rows.filter { it.channel == channel && it.id != id && !it.alone && it.played >= it.seconds * 500 }.maxOfOrNull { it.opened }
        override fun remind(video: String, now: Long) = error("")
        override fun left(videos: Collection<String>) = error("")
        override fun reach(id: String, place: Long, more: Long, watched: Boolean, alone: Boolean, published: Long?) = error("")
    }
}
