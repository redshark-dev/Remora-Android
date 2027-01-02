package io.github.redshark_dev.remora

import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.UPCOMING
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class NewsTest {
    private val requests = ConcurrentHashMap.newKeySet<String>()
    private var answer: (String) -> String = { throw IOException() }
    private var watched = emptySet<String>()
    private val stored = Stored("a", "b", "c")
    private val news = News(
        youtube {
            requests += it.substringBefore(' ').substringAfterLast('/')
            answer(it)
        },
        stored,
        Taps(),
        shorts().first,
        { watched },
    )

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `channels that fail or hang do not hold up the others`() {
        val release = CountDownLatch(1)
        answer = { request ->
            when {
                "channel_id=a" in request -> throw IOException()
                "channel_id=b" in request -> {
                    release.await()
                    "<html>"
                }
                "channel_id" in request -> feed("c1")
                else -> lengths("c1" to "1:00")
            }
        }
        news.refresh()
        runBlocking { stored.replaced.first { "c" in it } }
        assertNotNull(news.loading)
        release.countDown()
        finish()
        assertEquals(setOf("a", "b"), news.failed)
        assertEquals(listOf("1:00"), stored.newVideos("c").map { it.length })

        requests.clear()
        answer = { if ("channel_id" in it) feed("x") else throw IOException() }
        news.retry()
        finish()
        assertEquals(emptySet(), news.failed)
        assertEquals(setOf("videos.xml?channel_id=a", "videos.xml?channel_id=b", "browse?prettyPrint=false"), requests)
        assertEquals(listOf<String?>(null), stored.newVideos("a").map { it.length })
    }

    @Test
    fun `starting over does not wait for what hangs`() {
        val hanging = CountDownLatch(3)
        val release = CountDownLatch(1)
        answer = {
            hanging.countDown()
            release.await()
            throw IOException()
        }
        news.refresh()
        hanging.await()
        val first = news.loading
        answer = { if ("channel_id" in it) feed("x") else lengths("x" to "1:00") }
        news.startOver()
        assertNotEquals(first, news.loading)
        finish()
        assertEquals(null, news.loading)
        assertEquals(setOf("a", "b", "c"), stored.replaced.value.keys)
        assertEquals(emptySet(), news.failed)
        release.countDown()
    }

    @Test
    fun `a failure names its only channel, is told once and knows when nothing was reached`() {
        answer = { if ("channel_id=a" in it) throw Refused("", 404) else if ("channel_id" in it) feed() else lengths() }
        assertEquals(Triple(1, "Name of a", false), told { news.refresh() })
        assertEquals(null, told { news.refresh() })
        assertEquals(Triple(1, "Name of a", false), told { news.retry() })

        answer = { throw IOException() }
        assertEquals(Triple(2, null, true), told { news.refresh() })
        assertEquals(Triple(3, null, true), told { news.reload() })
    }

    @Test
    fun `watched videos leave with the next load, not before`() {
        fun shown() = runBlocking { news.videos.first().map { it.id } }
        answer = { throw IOException() }
        watched = setOf("1")
        news.refresh()
        finish()
        assertEquals(listOf("2"), shown())
        watched = setOf("2")
        assertEquals(listOf("2"), shown())
        news.refresh()
        finish()
        assertEquals(listOf("1"), shown())
    }

    private fun told(load: () -> Unit): Triple<Int, String?, Boolean>? {
        news.failure = null
        load()
        finish()
        return news.failure?.run { Triple(channels, name, offline) }
    }

    @Test
    fun `the page of a channel is asked for only when a time or the picture is missing`() {
        stored.replace("a", listOf(NewVideo("1", "a", "", 0, false, "Upcoming"), NewVideo("2", "a", "", 0, false, "2:00")), 0, "picture", null)
        answer = { if ("channel_id=a" in it) feed("1", "2") else if ("channel_id" in it) feed() else lengths("1" to "1:00") }
        news.reload()
        finish()
        assertEquals(mapOf("a" to "new", "b" to "new", "c" to "new"), stored.pictures.toMap())
        assertEquals(listOf("1:00" to "5 views", "2:00" to null), stored.newVideos("a").map { it.length to it.views })

        requests.clear()
        news.reload()
        finish()
        assertEquals(3, requests.size)
        assertEquals(emptyList(), requests.filter { "browse" in it })
    }

    @Test
    fun `tells when a video starts, also one that the page of the channel leaves out`() {
        val planned = """{"playabilityStatus":{"liveStreamability":{"liveStreamOfflineSlateRenderer":{"scheduledStartTime":"1798747200"}}},"videoDetails":{"title":"","author":"","channelId":"a"}}"""
        val running = """{"playabilityStatus":{},"videoDetails":{"title":"","author":"","channelId":"a"}}"""
        var facts: () -> String = { planned }
        answer = { if ("channel_id=a" in it) feed("1", "2") else if ("channel_id" in it) feed() else if ("/player" in it) facts() else lengths("1" to "1:00") }
        fun loaded(): Pair<String?, Long?> {
            news.reload()
            finish()
            return stored.newVideos("a")[1].run { length to start }
        }
        assertEquals("Upcoming" to 1_798_747_200_000, loaded())
        facts = { throw IOException() }
        assertEquals("Upcoming" to 1_798_747_200_000, loaded())
        facts = { running }
        assertEquals(null to null, loaded())
    }

    @Test
    fun `a channel subscribed to elsewhere shows so once the overview opens again`() {
        val stored = SubscribedChannel("a", "Name of a", null, null)
        news.subscribe("a", "Name of a", false)
        assertEquals(false, news.subscribed("a", stored))
        news.forgetLeft()
        assertEquals(true, news.subscribed("a", stored))
        finish()
    }

    @Test
    fun `ages read like those of YouTube`() {
        val hour = 3_600_000L
        val ages = listOf(-5L, 59 * 60_000L, hour, 23 * hour, 24 * hour, 13 * 24 * hour, 14 * 24 * hour, 30 * 24 * hour, 364 * 24 * hour, 800 * 24 * hour)
        assertEquals(
            listOf(
                "1 minute", "59 minutes", "1 hour", "23 hours", "1 day",
                "13 days", "2 weeks", "1 month", "12 months", "2 years",
            ),
            ages.map(::age),
        )
    }

    private fun finish() = runBlocking { news.viewModelScope.coroutineContext.job.children.toList().joinAll() }

    private fun feed(vararg ids: String) = ids.joinToString("", "<feed>", "</feed>") {
        "<entry><yt:videoId>$it</yt:videoId><title>T</title><link href='https://www.youtube.com/watch?v=$it'/><published>2026-01-01T00:00:00+00:00</published></entry>"
    }

    private fun lengths(vararg videos: Pair<String, String>) = videos.joinToString(prefix = """[{"avatar":{"thumbnails":[{"url":"new"}]}},""", postfix = "{}]", separator = "") { (id, length) ->
        """{"lockupViewModel":{"contentId":"$id","thumbnailBadgeViewModel":{"text":"$length"},"text":{"content":"5 views"}}},"""
    }

    @Test
    fun `tells only what came after the bell and nobody has watched`() {
        val videos = listOf("before" to 10L, "video" to 11L, "watched" to 12L, "short" to 13L, "reminded" to 14L).map { (id, published) -> NewVideo(id, "a", "", published, id == "short", "1:00") }
        for ((shorts, told) in listOf(false to listOf("video"), true to listOf("video", "short"))) assertEquals(told, videos.untold(10, emptySet(), setOf("watched"), setOf("reminded"), shorts).map { it.video })
        assertEquals(emptyList(), videos.untold(14, emptySet(), emptySet(), emptySet(), true))
    }

    @Test
    fun `tells a video that starts later once it can be watched`() {
        fun told(length: String?, views: String?, bell: Long, vararg waiting: String) = listOf(NewVideo("a", "a", "", 11, false, length, views)).untold(bell, waiting.toSet(), emptySet(), emptySet(), false).size
        assertEquals(listOf(0, 0), listOf(told(UPCOMING, null, 10), told(UPCOMING, null, 11, "a")))
        // Nobody could tell yet that it starts later.
        assertEquals(listOf(0, 1), listOf(told(null, null, 10), told(null, "5 views", 10)))
        assertEquals(listOf(1, 0), listOf(told("LIVE", null, 11, "a"), told("LIVE", null, 11)))
    }

    private class Stored(private vararg val channels: String) : Subscriptions {
        val pictures = ConcurrentHashMap<String, String>()
        val replaced = MutableStateFlow(emptyMap<String, List<NewVideo>>())

        override fun contains(channel: String) = error("")
        override fun add(subscription: Subscription) = error("")
        override fun leave(channel: String, now: Long) = Unit
        override fun rejoin(channel: String, now: Long, bell: Long?) = error("")
        override fun allRing() = error("")
        override fun paused() = error("")
        override fun ring(channel: String?, now: Long?) = error("")
        override fun startBells(now: Long) = error("")
        override fun told(channel: String, until: Long) = error("")
        override fun ringing() = error("")
        override fun withBell() = error("")
        override fun newVideo(video: String) = error("")
        override fun removeLeftBefore(until: Long) = Unit
        override fun channels() = flowOf(emptyList<SubscribedChannel>())
        override fun subscription(channel: String) = Subscription(channel, "Name of $channel", 0, picture = pictures[channel])
        override fun loadedUntil(until: Long) = channels.toList()
        override fun loaded(channel: String, now: Long, picture: String?, name: String?) = 1
        override fun newVideos() = flowOf(listOf("1", "2").map { NewVideoOfChannel(it, "", "", "", 0, false, null, null, null) })
        override fun newVideos(channel: String) = replaced.value[channel].orEmpty()
        override fun forget(channel: String) = Unit
        override fun add(videos: List<NewVideo>) = error("")
        override fun moveReminders() = error("")

        @Synchronized
        override fun replace(channel: String, videos: List<NewVideo>, now: Long, picture: String?, name: String?) {
            replaced.value += channel to videos
            picture?.let { pictures[channel] = it }
        }
    }
}
