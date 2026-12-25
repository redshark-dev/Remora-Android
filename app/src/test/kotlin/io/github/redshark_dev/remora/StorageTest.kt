package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.Shelf.Disliked
import io.github.redshark_dev.remora.Shelf.Liked
import io.github.redshark_dev.remora.Shelf.Saved
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageTest {
    @Test
    fun `a tap switches its shelf and replaces the other thumb`() {
        val cases = listOf(
            Triple(emptySet(), Saved, setOf(Saved)),
            Triple(setOf(Saved, Liked), Saved, setOf(Liked)),
            Triple(setOf(Saved, Liked), Disliked, setOf(Saved, Disliked)),
            Triple(setOf(Disliked), Liked, setOf(Liked)),
            Triple(setOf(Liked), Liked, emptySet()),
        )
        for ((before, tap, after) in cases) assertEquals(after, before.tapped(tap), "$tap on $before")
    }

    @Test
    fun `sorts a list by its order`() {
        fun kept(id: String, title: String, channel: String, seconds: Long, since: Long, position: Long = since) =
            Kept(id, "list", title, channel, seconds, null, since, position = position)
        // Moved to the order b, a, then c was added.
        val videos = listOf(kept("a", "élan", "Zoo", 30, 100, 1), kept("b", "Fall", "alps", 10, 200, 0), kept("c", "dune", "Berg", 20, 300))
        val orders = mapOf(
            ListOrder.Mine to "bac",
            ListOrder.Latest to "cba",
            ListOrder.Oldest to "abc",
            ListOrder.Title to "cab",
            ListOrder.Channel to "bca",
            ListOrder.Length to "bca",
        )
        for ((order, ids) in orders) assertEquals(ids, videos.arranged(order).joinToString("") { it.video }, "$order")
    }

    @Test
    fun `reads lengths and ages back from their words`() {
        for (seconds in listOf(7L, 754, 11_045)) assertEquals(seconds, secondsOf(clock(seconds * 1_000)))
        for (word in listOf(null, "LIVE", "")) assertEquals(0, secondsOf(word))
        for (age in listOf("1 minute ago", "23 hours ago", "13 days ago", "3 weeks ago", "11 months ago", "2 years ago"))
            assertEquals(age, age(millisOf("Streamed $age")!!))
        assertEquals(null, millisOf("12K watching"))
    }

    @Test
    fun `words how long a list is`() {
        for ((seconds, text) in listOf(0L to null, 5L to "1 min", 3_599L to "59 min", 3_600L to "1 h 0 min", 11_400L to "3 h 10 min")) assertEquals(text, duration(seconds))
    }
}
