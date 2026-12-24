package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Sort
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class OpenChannelTest {
    private val requests = ConcurrentLinkedQueue<String>()
    private val youtube = youtube { request ->
        requests += request
        if ("continuation" in request) """{"onResponseReceivedActions":[${video("old")}]}"""
        else """{"contents":[{"tabRenderer":{"title":"Videos"}},
            {"chipViewModel":{"text":"Oldest","continuationCommand":{"token":"oldest"}}},${video("new")}]}"""
    }

    private fun video(id: String) = """{"lockupViewModel":{"contentId":"$id","title":{"content":"T"}}}"""

    @Test
    fun `every order loads once and keeps its videos`() {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val channel = OpenChannel(youtube, scope, "id", "Name", null)
        fun videos() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }.let { channel.feed.videos.map { it.id } }
        assertEquals(listOf("new"), videos())
        assertEquals(Sort.Latest, channel.order?.sort)
        channel.show(channel.orders.last())
        assertEquals(listOf("old"), videos())
        channel.show(channel.orders.first())
        assertEquals(listOf("new"), videos())
        channel.show(channel.orders.last())
        assertEquals(listOf("old"), videos())
        assertEquals(2, requests.size)
    }
}
