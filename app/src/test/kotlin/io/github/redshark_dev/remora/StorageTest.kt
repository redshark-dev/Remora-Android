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

    private fun kept(id: String, title: String = "", channel: String = "", seconds: Long = 0, since: Long = 0, position: Long = since) =
        Kept(id, "list", title, channel, seconds, null, since, position = position)

    @Test
    fun `moves videos while a list is edited`() {
        val editing = Editing("", listOf(kept("b", since = 2), kept("a", since = 1), kept("d", since = 4), kept("c", since = 3)))
        fun order() = editing.videos.joinToString("") { it.video }
        assertEquals("abcd", order())
        editing.move("a", "c")
        assertEquals("bcad", order())
        editing.move("d", "b")
        assertEquals("dbca", order())
        // A step goes past the removed ones.
        editing.mark("b", true)
        assertEquals(listOf("d", "a", null), listOf(editing.next("c", -1), editing.next("c", 1), editing.next("a", 1)))
    }

    @Test
    fun `sorts a list by its order`() {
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
