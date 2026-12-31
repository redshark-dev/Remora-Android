package io.github.redshark_dev.remora

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import io.github.redshark_dev.remora.youtube.Kind
import io.github.redshark_dev.remora.youtube.Post
import io.github.redshark_dev.remora.youtube.Sort
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class OpenChannelTest {
    private val requests = ConcurrentLinkedQueue<String>()
    private val taps = Taps()
    private val youtube = youtube { request ->
        requests += request
        if ("query" in request) """{"contents":[${video("found")}]}"""
        else if ("continuation" in request) """{"onResponseReceivedActions":[${video("old")}]}"""
        else """{"contents":[{"tabRenderer":{"title":"Videos"}},
            {"chipViewModel":{"text":"Oldest","continuationCommand":{"token":"oldest"}}},${video("new")}]}"""
    }

    private fun video(id: String) = """{"lockupViewModel":{"contentId":"$id","title":{"content":"T"}}}"""

    @Test
    fun `every order loads once and keeps its videos, also behind a search`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null)
        fun videos() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }.let { channel.shown(Category.Videos).map { it.id } }
        assertEquals(listOf("new"), videos())
        assertEquals(Sort.Latest, channel.order?.sort)
        channel.show(channel.orders.last())
        assertEquals(listOf("old"), videos())
        channel.show(channel.orders.first())
        assertEquals(listOf("new"), videos())
        channel.show(channel.orders.last())
        assertEquals(listOf("old"), videos())
        assertEquals(2, requests.size)
        channel.query.setTextAndPlaceCursorAtEnd(" ")
        channel.search()
        assertFalse(channel.searched(Category.Videos))
        channel.query.setTextAndPlaceCursorAtEnd("word ")
        channel.search()
        assertEquals(listOf("found"), videos())
        assertContains(requests.last(), "\"word\"")
        channel.endSearch()
        assertEquals(listOf("old"), videos())
        assertEquals(3, requests.size)
    }

    @Test
    fun `the tab of Shorts leaves and comes back with the setting`() {
        val (shorts, settings) = shorts(hide = true)
        val youtube = youtube { """{"contents":[{"tabRenderer":{"title":"Videos"}},{"tabRenderer":{"title":"Shorts"}}]}""" }
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val channel = OpenChannel(youtube, taps, shorts, scope, "id", "Name", null)
        runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        assertEquals(listOf(Category.Videos), channel.categories)
        settings[Switch.HideShorts] = false
        assertEquals(listOf(Category.Videos, Category.Shorts), channel.categories)
    }

    @Test
    fun `Shorts load on the first look, and a search goes through their titles`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        var asked = 0
        val youtube = youtube {
            if (asked++ == 0) """{"contents":[{"tabRenderer":{"title":"Shorts"}}]}"""
            else """{"contents":[${short("a", "Heavy Duty Drones")},${short("b", "Duty free")}]}"""
        }
        val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null)
        fun shorts() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }.let { channel.shown(Category.Shorts).map { it.id } }
        assertEquals(emptyList(), shorts())
        assertEquals(listOf(Category.Shorts), channel.categories)
        repeat(2) { channel.loadShorts() }
        assertEquals(listOf("a", "b"), shorts())
        channel.startSearch()
        channel.query.setTextAndPlaceCursorAtEnd("drones heavy ")
        channel.search()
        assertEquals(listOf("a"), shorts())
        channel.endSearch()
        assertEquals(listOf("a", "b"), shorts())
        assertEquals(2, asked)
    }

    @Test
    fun `a search goes through the text of the posts`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        fun post(id: String, text: String) = """{"backstagePostRenderer":{"postId":"$id","contentText":{"runs":[$text]}}}"""
        val youtube = youtube { request ->
            requests += request
            if (requests.size == 1) """{"contents":[{"tabRenderer":{"title":"Posts"}}]}"""
            else """{"contents":[${post("a", """{"text":"New sea"},{"text":"son tomorrow"}""")},${post("b", """{"text":"Tomorrow"}""")}]}"""
        }
        val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null)
        fun settle() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        settle()
        channel.loadPosts()
        settle()
        assertEquals(listOf("a", "b"), channel.foundPosts.map { it.id })
        channel.query.setTextAndPlaceCursorAtEnd("season tom")
        assertEquals(listOf("a"), channel.foundPosts.map { it.id })
        assertEquals(2, requests.size)
    }

    @Test
    fun `a linked post opens the posts and stands first, once`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val youtube = youtube { """{"contents":[{"tabRenderer":{"title":"Videos"}},{"tabRenderer":{"title":"Posts"}},{"backstagePostRenderer":{"postId":"new"}},{"backstagePostRenderer":{"postId":"old","voteCount":{"simpleText":"7"}}}]}""" }
        for ((id, order) in listOf("old" to listOf("old", "new"), "older" to listOf("older", "new", "old"))) {
            val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null, linked = Post(id, emptyList(), null, null, emptyList(), emptyList(), null, emptyList(), null, null))
            fun wait() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
            wait()
            assertEquals(Category.Posts, channel.category(channel.pager.currentPage))
            channel.loadPosts()
            wait()
            assertEquals(order, channel.posts.items.map { it.id })
            assertEquals(if (id == "old") "7" else null, channel.posts.items.first().likes)
        }
    }

    @Test
    fun `what was tapped on a post is there with the posts of the next look`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val youtube = youtube { """{"contents":[{"tabRenderer":{"title":"Posts"}},{"backstagePostRenderer":{"postId":"a"}}]}""" }
        fun settle() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        fun open() = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null).also {
            settle()
            it.loadPosts()
            settle()
        }
        val channel = open()
        assertEquals(emptyMap(), channel.tapped)
        val last = PostTap("a", Shelf.Disliked, 2)
        listOf(PostTap("a", Shelf.Liked), PostTap("a", choice = 2), last).forEach(channel::tap)
        assertEquals(last, channel.tapped["a"])
        settle()
        assertEquals(mapOf("a" to last), open().tapped)
    }

    /** The first answer is there before the call that asked for it returns. */
    private class AnswersFirst : CoroutineDispatcher() {
        private val asked = AtomicBoolean()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            block.run()
            if (!asked.getAndSet(true)) runBlocking { context.job.join() }
        }
    }

    @Test
    fun `lists load once per kind, a search goes through all of them, and one that fails stays alone`() {
        val scope = CoroutineScope(AnswersFirst() + SupervisorJob())
        fun list(id: String, title: String) = """{"lockupViewModel":{"contentId":"$id","title":{"content":"$title"}}}"""
        val youtube = youtube { request ->
            requests += request
            when {
                "VLa" in request -> """{"contents":[${video("first")}]}"""
                "EglwbGF5" in request -> """{"contents":[${list("a", "Big History")},${list("b", "Physics")}]}"""
                "Egdjb3Vy" in request -> """{"contents":[${list("a", "Big History")}]}"""
                "Eghwb2Rj" in request -> ""
                else -> """{"contents":[${listOf("Playlists", "Courses", "Podcasts").joinToString { """{"tabRenderer":{"title":"$it"}}""" }}],
                    "header":{"pageHeaderRenderer":{"pageTitle":"Full Name"}}}"""
            }
        }
        val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "handle", null)
        fun settle() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        settle()
        assertEquals("Full Name", channel.name)
        assertEquals(listOf(Category.Lists), channel.categories)
        assertEquals(listOf(Kind.Courses), channel.shownSections.map { it.kind })
        repeat(2) { channel.loadLists() }
        settle()
        assertEquals(listOf(Kind.Courses to 1, Kind.Podcasts to 0, Kind.Playlists to 2), channel.sections.map { it.kind to it.lists.items.size })
        assertIs<Feed.Rest.Failed>(channel.sections[1].lists.rest)
        assertEquals(channel.sections, channel.shownSections)
        channel.query.setTextAndPlaceCursorAtEnd("hist big")
        assertEquals(listOf("a"), channel.foundLists.map { it.id })
        repeat(2) { channel.open(channel.kept(channel.foundLists.single())) }
        settle()
        assertEquals(listOf("first"), channel.openList?.feed?.items?.map { it.id })
        assertEquals(5, requests.size)
    }

    private fun short(id: String, title: String) =
        """{"shortsLockupViewModel":{"reelWatchEndpoint":{"videoId":"$id"},"primaryText":{"content":"$title"}}}"""

    @Test
    fun `the info loads on the first look and again after an error`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
        var info = "{}"
        var asked = 0
        val youtube = youtube { request ->
            if ("continuation" in request) info.also { asked++ }
            else """{"contents":[{"tabRenderer":{"title":"Videos"}}],"header":{"pageHeaderViewModel":{"description":{"descriptionPreviewViewModel":
                {"description":{"content":"Start"},"continuationCommand":{"token":"info"}}}}}}"""
        }
        fun settle() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        val channel = OpenChannel(youtube, taps, shorts().first, scope, "id", "Name", null)
        settle()
        assertEquals(listOf("Start", 0), listOf(channel.line, asked))
        channel.show(Inner.Info, true)
        settle()
        assertEquals(R.string.loading_failed, channel.infoFailure)
        info = """{"aboutChannelViewModel":{"description":"All"}}"""
        channel.loadInfo()
        settle()
        assertEquals(listOf("All", null), listOf(channel.info?.text, channel.infoFailure))
        channel.show(Inner.Info, false)
        channel.show(Inner.Info, true)
        settle()
        assertEquals(2, asked)
    }
}
