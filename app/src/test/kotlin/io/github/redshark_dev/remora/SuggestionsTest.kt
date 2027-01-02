package io.github.redshark_dev.remora

import androidx.room.RoomRawQuery
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class SuggestionsTest {
    private val now = 1_000 * DAY
    private val source = Source.Watched("seen", 1.0)

    @Test
    fun `learning adds up, fades by half in 60 days and never falls below nothing`() {
        val stored = Learned()
        stored.learn("a", "A", 0.0, 1.0, 0)
        stored.learn("a", "A", 0.8, -0.8, 0)
        stored.learn("a", "New name", 1.0, 0.0, 60 * DAY)
        val learned = stored.of("a")!!
        assertEquals("New name", learned.name)
        assertEquals(1.4, learned.good, 1e-9)
        assertEquals(0.1, learned.bad, 1e-9)
        stored.learn("a", "A", -LIKE * 2, 0.0, 60 * DAY)
        assertEquals(0.0, stored.of("a")!!.good)
    }

    @Test
    fun `what was watched and tapped counts together, each faded from its own time`() {
        val all = listOf(Preference("a", "A", 1.0, 2.0, 0), Preference("a", "A", SUBSCRIBED, 0.0, 60 * DAY), Preference("b", "B", TAPPED, 0.0, 60 * DAY))
        assertEquals(listOf(Preference("a", "A", 2.5, 1.0, 60 * DAY), Preference("b", "B", 0.5, 0.0, 60 * DAY)), all.together(60 * DAY))
    }

    @Test
    fun `a share is never more than the whole`() {
        assertEquals(listOf(0.5, 1.0, 0.0), listOf(share(5_000, 10), share(30_000, 10), share(30_000, 0)))
    }

    @Test
    fun `leaves out what was opened or shown and shows nothing twice`() {
        val other = Source.Watched("seen too", 1.0)
        val found = listOf("seen", "shown", "a", "b").flatMap { listOf(related(it, it), related(it, it, other)) }
        assertEquals(setOf("a", "b"), rank(found, seen = listOf(seen("seen")), shown = setOf("shown")).ids().also { assertEquals(2, it.size) }.toSet())
    }

    @Test
    fun `the same seed gives the same page, with at most 2 of a channel and 20 in all`() {
        val found = (0 until 90).map { related("$it", "channel ${it / 3}") }
        val page = rank(found)
        assertEquals(page.ids(), rank(found).ids())
        assertEquals(20, page.videos.size)
        assertTrue(page.videos.groupBy { it.channelId }.values.all { it.size <= 2 })
        val shared = (0 until 5).map { Candidate(SearchResult("$it", "", "A and B", null, null, "1:00", null), source) }
        assertEquals(2, rank(shared).videos.size, "several channels made them, so only their names are known")
    }

    @Test
    fun `starts with new videos of the channels watched most`() {
        val liked = listOf(liked("often", 9.0), liked("sometimes", 3.0), liked("rarely", 2.0), liked("least", 1.0))
        val found = listOf(related("x", "unknown")) + listOf(
            new("least", 0), new("rarely", 1), new("sometimes", 2), new("often", 3), new("often", 14), new("often", 15),
        )
        assertEquals(listOf("often 3", "sometimes 2", "rarely 1", "x"), rank(found, liked).ids())
        assertEquals(listOf("often 14"), rank(listOf(new("often", 14), new("sometimes", 15)), liked).ids())
    }

    @Test
    fun `familiar and new channels take turns and fill up for each other`() {
        val liked = (0 until 20).map { liked("known $it", 3.0) }
        val familiar = (0 until 20).map { related("k$it", "known $it") }
        val others = (0 until 20).map { related("n$it", "unknown $it") }
        assertEquals("knknknknknknknknknkn", rank((familiar + others).shuffled(Random(1)), liked).ids().joinToString("") { it.take(1) })
        assertEquals("knknnnnnnnnnnnnnnnnn", rank(familiar.take(2) + others, liked).ids().joinToString("") { it.take(1) })
    }

    @Test
    fun `videos from the same source do not follow each other while there are others`() {
        val sources = (0 until 4).map { Source.Watched("source $it", 1.0) }
        val found = (0 until 40).map { related("$it", "channel $it", sources[it % 4]) }
        val from = rank(found).ids().map { it.toInt() % 4 }
        assertTrue(from.zipWithNext().none { (one, next) -> one == next }, "$from")
        assertEquals(5, rank(found.filter { it.source == sources[0] }.take(5)).videos.size, "a single source")
    }

    @Test
    fun `a dislike lowers its channel and related videos count by their sources`() {
        val disliked = Preference("disliked", "", 1.0, DISLIKE, now)
        val found = listOf(related("bad", "disliked"), related("good", "unknown"))
        assertTrue(first(found, listOf(disliked))["good"]!! > 700)
        val stronger = listOf(related("one", "a"), related("two", "b"), related("two", "b", Source.Watched("other", 1.0)))
        assertTrue(first(stronger)["two"]!! > 550)
    }

    @Test
    fun `old interest fades`() {
        val old = liked("a", 1.0).copy(since = now - 61 * DAY)
        assertEquals(emptyList(), favourites(listOf(old.at(now))))
        assertEquals(listOf("a"), favourites(listOf(old)).map { it.channel })
        val seen = listOf(seen("old", opened = now - 300 * DAY), seen("fresh", opened = now))
        val drawn = Random(1).let { random -> (1..1000).count { sources(emptyList(), seen, emptyList(), emptyList(), now, random).first() == Source.Watched("fresh", 1.0) } }
        assertTrue(drawn > 900, "$drawn")
    }

    @Test
    fun `sources are what was watched, and the channel where the history no longer holds it`() {
        val seen = listOf(seen("a"), seen("disliked").copy(thumb = Shelf.Disliked), seen("not played", played = 0), seen("live").copy(seconds = 0), seen("imported", played = 0).copy(seconds = 0), seen("by itself").copy(alone = true))
        val found = sources(listOf(liked("known", 1.0), liked("cleared", 4.0)), seen, emptyList(), emptyList(), now, Random(1))
        assertEquals(setOf(Source.Watched("a", 1.0), Source.Watched("imported", 0.5), Source.Watched("by itself", 0.5), Source.Channel("cleared", 1.0)), found.toSet())
        assertEquals(8, sources(emptyList(), (0 until 20).map { seen("$it") }, emptyList(), emptyList(), now, Random(1)).size)
    }

    @Test
    fun `what somebody said fades like a video, and all channels never watched or liked are worth 1`() {
        val words = listOf(Word("hiking", now), Word("chess", now - 60 * DAY))
        val found = sources(listOf(liked("tapped", 2.0), liked("b", 0.1)), listOf(seen("a")), words, listOf("known", "tapped", "b", "c"), now, Random(1))
        assertEquals(setOf(Source.Watched("a", 1.0), Source.Said("hiking", 1.0), Source.Said("chess", 0.5), Source.Channel("tapped", 1.0), Source.Channel("b", 0.5), Source.Channel("c", 0.5)), found.toSet())
    }

    @Test
    fun `a word leads to what a search finds, and once all of it was shown to what is related`() = runBlocking {
        val youtube = youtube { request ->
            if ("\"hiking\"" in request) """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[{"compactVideoRenderer":{"videoId":"found","title":{"runs":[{"text":"T"}]}}}]}}]}}}"""
            else """{"lockupViewModel":{"contentId":"related","contentType":"LOCKUP_CONTENT_TYPE_VIDEO","title":{"content":"T"}}}"""
        }
        fun suggestions(vararg tired: String) = Suggestions(youtube, Learned(tired = tired.toList()).apply { like(listOf(Word("hiking", System.currentTimeMillis()))) }, Past())
        assertEquals(listOf("found"), suggestions().page(emptySet()).ids())
        assertEquals(listOf("related"), suggestions().page(setOf("found")).ids())
        assertEquals(listOf("related"), suggestions("found").page(emptySet()).ids(), "shown often enough")
    }

    @Test
    fun `reminds of an unfinished video once and at most once a week`() {
        val left = seen("left", played = 25_000, opened = now - 3 * DAY)
        fun reminder(vararg seen: Seen) = rank(emptyList(), seen = seen.toList()).also { assertEquals(listOfNotNull(it.reminder), it.ids()) }.reminder
        assertEquals("left", reminder(left))
        val not = listOf(
            left.copy(played = 24_999), left.copy(opened = left.opened + 1), left.copy(watched = true),
            left.copy(thumb = Shelf.Disliked), left.copy(reminded = now - 100 * DAY),
        )
        for (video in not) assertEquals(null, reminder(video), "$video")
        val other = left.copy(video = "other", watched = true)
        assertEquals(null, reminder(left, other.copy(reminded = now - 7 * DAY + 1)))
        assertEquals("left", reminder(left, other.copy(reminded = now - 7 * DAY)))
    }

    @Test
    fun `sources that fail are left out, and nothing learned asks nothing`() = runBlocking {
        val time = System.currentTimeMillis()
        val learned = Learned().apply { put(Preference("known", "Known", 1.0, 0.0, time)) }
        val history = Past(seen("good", opened = time), seen("bad", opened = time), seen("left", played = 50_000, opened = time - 4 * DAY))
        var works = true
        val youtube = youtube { request ->
            if (!works || "next" !in request || "\"bad\"" in request) throw IOException()
            """{"lockupViewModel":{"contentId":"found","contentType":"LOCKUP_CONTENT_TYPE_VIDEO","title":{"content":"T"}}}"""
        }
        val page = Suggestions(youtube, learned, history).page(emptySet())
        assertEquals(listOf("left", "found"), page.ids())
        assertEquals(listOf("left"), history.reminded)

        works = false
        assertFailsWith<IOException> { Suggestions(youtube, learned, history).page(emptySet()) }
        assertEquals(listOf("left"), history.reminded)
        assertEquals(emptyList(), Suggestions(youtube, Learned(), Past()).page(emptySet()).ids())
    }

    private fun rank(found: List<Candidate>, liked: List<Preference> = emptyList(), seen: List<Seen> = emptyList(), shown: Set<String> = emptySet(), random: Random = Random(1)) =
        rank(liked, seen, found, shown, now, random)

    private fun Suggested.ids() = videos.map { it.id }

    /** How often each video stands first in 1000 pages. */
    private fun first(found: List<Candidate>, liked: List<Preference> = emptyList()) =
        Random(1).let { random -> (1..1000).groupingBy { rank(found, liked, random = random).ids().first() }.eachCount() }

    private fun liked(channel: String, good: Double) = Preference(channel, channel, good, 0.0, now)

    private fun related(id: String, channel: String, source: Source = this.source, length: String = "1:00") =
        Candidate(SearchResult(id, "", channel, null, null, length, null, channelId = channel), source)

    private fun new(channel: String, days: Int) =
        Candidate(SearchResult("$channel $days", "", channel, null, null, "1:00", null, channelId = channel), null, now - days * DAY)

    private fun seen(video: String, played: Long = 100_000, opened: Long = now) = Seen(video, "", "known", "Known", 100, null, null, opened, played)

    private class Past(private vararg val seen: Seen) : History {
        val reminded = mutableListOf<String>()
        override fun openings(query: RoomRawQuery) = error("")
        override fun seen() = seen.toList()
        override fun remind(video: String, now: Long) {
            reminded += video
        }
        override fun opening(id: String) = error("")
        override fun left(videos: Collection<String>) = error("")
        override fun watched() = error("")
        override fun opened() = error("")
        override fun channel(video: String) = error("")
        override fun halfSeen(channel: String, id: String) = error("")
        override fun unwatch(video: String) = error("")
        override fun remove(id: String) = error("")
        override fun clear() = error("")
        override fun add(opening: Opening) = error("")
        override fun reach(id: String, place: Long, more: Long, watched: Boolean, alone: Boolean, published: Long?) = error("")
    }
}
