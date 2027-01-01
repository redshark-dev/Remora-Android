package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Refused
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

/** The answer to token 1 names token 2. The chat waits during a request, so what shows then is what all answers before it left. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveChatTest {
    private val asked = ConcurrentLinkedQueue<Pair<String, Long>>()

    /** The stream ends with this request. */
    private var last = 3
    private lateinit var test: TestScope
    private lateinit var answer: (token: String) -> String
    private val chat = LiveChat(
        youtube { request ->
            val token = request.substringAfter("\"continuation\":\"").substringBefore('"')
            asked += token to (test.currentTime + 500) / 1_000
            answer(token)
        },
        "1",
        chosen = true,
    )

    private fun run(body: suspend TestScope.() -> Unit) = runTest {
        test = this
        body()
    }

    private suspend fun follow() = chat.follow { asked.size < last }

    private fun page(token: String, ids: Iterable<Any>, vararg removed: String): String {
        val added = ids.map {
            """{"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"$it","authorExternalChannelId":"of $it","authorName":{"simpleText":"@a"}}}}}"""
        }
        val gone = removed.map { if (it.startsWith("of")) """{"removeChatItemByAuthorAction":{"externalChannelId":"$it"}}""" else """{"removeChatItemAction":{"targetItemId":"$it"}}""" }
        val orders = listOf("1", "all").map { """{"continuation":{"reloadContinuationData":{"continuation":"$it"}}}""" }
        return """{"liveChatContinuation":{"continuations":[{"invalidationContinuationData":{"timeoutMs":10000,"continuation":"${(token.toIntOrNull() ?: 10) + 1}"}}],
            "header":{"sortFilterSubMenuRenderer":{"subMenuItems":$orders}},"actions":${added + gone}}}"""
    }

    private fun shown() = chat.rows.map { it.id }

    @Test
    fun `asks when YouTube says so, until the stream ends`() = run {
        answer = { page(it, if (it == "2") (20..90) else listOf(it)) }
        follow()
        assertEquals(listOf("1" to 0L, "2" to 10L, "3" to 20L), asked.toList())
        assertEquals(listOf("3") + (90 downTo 20).map(Int::toString) + "1", shown())
        follow()
        assertEquals(3, asked.size)
    }

    @Test
    fun `YouTube ends the chat before the player notices`() = run {
        last = 9
        answer = { if (it == "2") "{}" else page(it, listOf(it)) }
        follow()
        assertEquals(listOf("1", "2"), asked.map { it.first })
        assertEquals(listOf("1"), shown())
        assertNull(chat.failed)
    }

    @Test
    fun `keeps the newest messages of a busy chat`() = run {
        last = 9
        answer = { page(it, (it.toInt() * 100 until it.toInt() * 100 + 100)) }
        follow()
        assertEquals((999 downTo 750).map(Int::toString), shown())
    }

    @Test
    fun `nothing moves while the user reads further up`() = run {
        last = 6
        answer = {
            if (it == "2") chat.following = false
            if (it == "5") {
                assertEquals(listOf("1"), shown())
                chat.following = true
                assertEquals(listOf("4", "3", "2", "1"), shown())
            }
            page(it, listOf(it))
        }
        follow()
        assertEquals(listOf("6", "5", "4", "3", "2", "1"), shown())
    }

    @Test
    fun `takes back what was removed`() = run {
        answer = { if (it == "3") page(it, listOf("f"), "b", "of c", "f") else page(it, if (it == "1") listOf("a", "b") else listOf("c", "d")) }
        follow()
        assertEquals(listOf("d", "a"), shown())
    }

    @Test
    fun `a failure shows once and does not stop the next request`() = run {
        last = 5
        var failed: Any? = null
        answer = {
            when (asked.size) {
                2 -> throw IOException()
                3 -> {
                    failed = assertNotNull(chat.failed)
                    throw IOException()
                }
                4 -> {
                    assertSame(failed, chat.failed)
                    assertEquals(listOf("1"), shown())
                    throw Refused("", 403)
                }
            }
            page(it, listOf(it))
        }
        follow()
        assertEquals(listOf("1" to 0L, "2" to 10L, "2" to 20L, "2" to 30L, "1" to 40L), asked.toList())
        assertNull(chat.failed)
        assertEquals(listOf("1"), shown())
    }

    @Test
    fun `stops while it is closed and goes on where it was`() = run {
        last = 9
        val open = launch(start = CoroutineStart.LAZY) { follow() }
        answer = {
            if (it == "3") open.cancel()
            page(it, listOf(it))
        }
        open.join()
        assertEquals(listOf("2", "1"), shown())
        last = 4
        follow()
        assertEquals(listOf("1", "2", "3", "3"), asked.map { it.first })
        assertEquals(listOf("3", "2", "1"), shown())
    }

    @Test
    fun `another order starts anew`() = run {
        last = 1
        answer = { page(it, listOf(it)) }
        assertEquals(listOf(ChatOrder.Top), chat.orders)
        follow()
        chat.show(ChatOrder.All)
        assertEquals(emptyList(), shown())
        assertNotNull(chat.request)
        follow()
        assertEquals(listOf("all"), shown())
    }
}
