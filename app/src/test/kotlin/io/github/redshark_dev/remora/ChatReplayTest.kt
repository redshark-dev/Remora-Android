package io.github.redshark_dev.remora

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/** A stream of 1,000 s with 1 message each second, named after it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatReplayTest {
    private val requests = ConcurrentLinkedQueue<String>()
    private var offline = false
    private val scope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
    private val chat = ChatReplay(
        youtube { request ->
            val token = request.substringAfter("\"continuation\":\"").substringBefore('"')
            val second = request.substringAfter("\"playerOffsetMs\":\"", "").substringBefore('"').toIntOrNull()?.div(1_000)
            requests += listOfNotNull(token, second).joinToString(" at ")
            if (offline) throw IOException()
            if (second != null) page(second - 50, second + 50) else page(token.toInt(), token.toInt() + 50)
        },
        "start",
        scope,
        chosen = false,
    )

    private fun page(from: Int, until: Int): String {
        val messages = (maxOf(from, 0) until minOf(until, 1_000)).map {
            """{"replayChatItemAction":{"videoOffsetTimeMsec":"${it * 1_000}","actions":[{"addChatItemAction":{"item":
            {"liveChatTextMessageRenderer":{"id":"$it","authorName":{"simpleText":"@a"}}}}}]}}"""
        }
        val next = if (until < 1_000) """{"liveChatReplayContinuationData":{"continuation":"$until"}}""" else ""
        val orders = listOf("start", "all").map { """{"continuation":{"reloadContinuationData":{"continuation":"$it"}}}""" }
        return """{"liveChatContinuation":{"continuations":[$next],"header":{"sortFilterSubMenuRenderer":{"subMenuItems":$orders}},"actions":$messages}}"""
    }

    private fun follow(second: Int) {
        chat.follow(second * 1_000L)
        settle()
    }

    private fun settle() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }

    /** The newest and the oldest message that show. */
    private fun shown() = chat.rows.run { firstOrNull()?.id to lastOrNull()?.id }

    private fun asked() = requests.toList().also { requests.clear() }

    @Test
    fun `follows the video and loads ahead`() {
        assertEquals(emptyList(), asked())
        follow(100)
        assertEquals("100" to "50", shown())
        for (second in 101..124) follow(second)
        assertEquals("124" to "50", shown())
        assertEquals(listOf("start at 100"), asked())
        follow(125)
        assertEquals("125" to "50", shown())
        assertEquals(listOf("150"), asked())
    }

    @Test
    fun `a seek loads only what is missing and leads back to the time`() {
        follow(100)
        chat.following = false
        follow(60)
        assertEquals("60" to "50", shown())
        assertEquals(true, chat.following)
        assertEquals(listOf("start at 100"), asked())
        follow(500)
        assertEquals("500" to "450", shown())
        follow(10)
        assertEquals("10" to "0", shown())
        assertEquals(listOf("start at 500", "start at 10"), asked())
    }

    @Test
    fun `the end of the chat holds until the end of the video`() {
        follow(990)
        follow(5_000)
        assertEquals("999" to "940", shown())
        assertEquals(listOf("start at 990"), asked())
    }

    @Test
    fun `loads what was said earlier up to the start`() {
        follow(60)
        fun more() = chat.earlier.more(assertIs<Feed.Rest.More>(chat.earlier.rest)).also { settle() }
        more()
        assertEquals("60" to "0", shown())
        more()
        assertEquals(Feed.Rest.End, chat.earlier.rest)
        follow(5)
        assertEquals("5" to "0", shown())
        assertEquals(listOf("start at 60", "start at 10", "start at 0"), asked())
    }

    @Test
    fun `the other order starts at the time of the video`() {
        assertEquals(listOf(ChatOrder.Top), chat.orders)
        follow(100)
        chat.show(ChatOrder.All)
        settle()
        assertEquals("100" to "50", shown())
        follow(300)
        assertEquals(listOf("start at 100", "all at 100", "all at 300"), asked())
    }

    @Test
    fun `a failure waits for the user or a seek`() {
        offline = true
        follow(100)
        follow(101)
        assertEquals(listOf("start at 100"), asked())
        follow(200)
        follow(203)
        offline = false
        assertIs<Feed.Rest.Failed>(chat.feed.rest).retry()
        settle()
        assertEquals("203" to "153", shown())
        assertEquals(listOf("start at 200", "start at 203"), asked())
    }
}
