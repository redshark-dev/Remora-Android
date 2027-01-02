package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class StockTest {
    private fun kept(video: String, list: String, since: Long = 0) = Kept(video, list, "", "", 0, null, since)

    private fun opening(id: String, video: String) = Opening(id, video, "", "", "", 0, null, null, 0)

    private val file = Stock(
        subscriptions = listOf(Subscription("UCa", "A", 1), Subscription("UCb", "B", 2)),
        history = listOf(opening("1", "a"), opening("2", "a"), opening("3", "b")),
        words = listOf(Word("hiking", 1)),
        lists = listOf(OwnList("Saved", "", 0, ListOrder.Title), OwnList("own", "Mine", 5)),
        kept = listOf(kept("a", "Saved"), kept("a", "own"), kept("b", "own"), kept("a", "Liked")),
        playlists = listOf(KeptPlaylist("PL", "", null, null, null, 0)),
        skipped = listOf(Skipped(2026, 5_000), Skipped(2027, 9_000)),
        shared = listOf(SharedVideo("a", "UCa", "A", 1)),
        shown = listOf(ShownVideo("c", "UCa", "A", 3, 1)),
        settings = mapOf("Theme" to "Dark"),
    )

    @Test
    fun `importing twice changes nothing`() = assertEquals(Stock(), file.newTo(file))

    @Test
    fun `an empty device takes everything`() {
        assertEquals(file, file.newTo(Stock(settings = emptyMap())))
        assertEquals(listOf(2, 2, 4), listOf(Part.Subscriptions, Part.History, Part.Lists).map(file::count))
    }

    @Test
    fun `what exists stays as it is`() {
        val device = Stock(
            subscriptions = listOf(Subscription("UCa", "Renamed", 9)),
            history = listOf(opening("1", "a"), opening("3", "b")),
            lists = listOf(OwnList("own", "Renamed", 9)),
            kept = listOf(kept("a", "own", 9), kept("a", "Disliked")),
            skipped = listOf(Skipped(2027, 1_000)),
            settings = mapOf("Theme" to "Light", "Vibration" to "Off"),
        )
        val new = file.newTo(device)
        assertEquals(listOf("UCb"), new.subscriptions.map { it.channel })
        assertEquals(listOf("2"), new.history.map { it.id })
        assertEquals(listOf("Saved"), new.lists.map { it.id })
        // Nobody likes and dislikes the same video.
        assertEquals(listOf("a" to "Saved", "b" to "own"), new.kept.map { it.video to it.list })
        assertEquals(listOf(Skipped(2026, 5_000)), new.skipped)
        assertEquals(file.settings, new.settings)
        // Saved and own gain a video, the playlist is new.
        assertEquals(3, new.count(Part.Lists))
    }

    @Test
    fun `takes only the chosen parts`() {
        assertEquals(Stock(), file.only(emptySet()))
        assertEquals(file, file.only(Part.entries.toSet()))
        assertEquals(Stock(subscriptions = file.subscriptions, settings = file.settings), file.only(setOf(Part.Subscriptions, Part.Settings)))
    }
}
