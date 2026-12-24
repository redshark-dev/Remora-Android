package io.github.redshark_dev.remora

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import io.github.redshark_dev.remora.youtube.Sort
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class OpenChannelTest {
    private val requests = ConcurrentLinkedQueue<String>()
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
        val channel = OpenChannel(youtube, scope, "id", "Name", null)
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
    fun `Shorts load on the first look, and a search goes through their titles`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        var asked = 0
        val youtube = youtube {
            if (asked++ == 0) """{"contents":[{"tabRenderer":{"title":"Shorts"}}]}"""
            else """{"contents":[${short("a", "Heavy Duty Drones")},${short("b", "Duty free")}]}"""
        }
        val channel = OpenChannel(youtube, scope, "id", "Name", null)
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
        val channel = OpenChannel(youtube, scope, "id", "Name", null)
        settle()
        assertEquals("Start", channel.line)
        assertEquals(0, asked)
        channel.showInfo(true)
        settle()
        assertEquals(R.string.loading_failed, channel.infoFailure)
        info = """{"aboutChannelViewModel":{"description":"All"}}"""
        channel.loadInfo()
        settle()
        assertEquals(listOf("All", null), listOf(channel.info?.text, channel.infoFailure))
        channel.showInfo(false)
        channel.showInfo(true)
        settle()
        assertEquals(2, asked)
    }
}
