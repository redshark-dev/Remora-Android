package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.Entry
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

class FeedTest {
    private class Item(override val id: String) : Entry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val asked = mutableListOf<String>()
    private var pages = emptyMap<String, Batch<Item>>()

    private fun feed(patience: Int?) = Feed(
        scope,
        R.string.loading_failed,
        { token ->
            asked += token
            pages[token] ?: throw IOException()
        },
        { it.id.startsWith("hidden") },
        patience,
    )

    private fun page(next: String?, vararg ids: String) = Batch(ids.map(::Item), next)

    private fun Feed<Item>.more() {
        more(assertIs<Feed.Rest.More>(rest))
        finish()
    }

    private fun finish() = runBlocking {
        while (true) (scope.coroutineContext.job.children.firstOrNull() ?: break).join()
    }

    @Test
    fun `pages that bring nothing are passed over until there were 3 in a row`() {
        pages = mapOf("2" to page("3", "a"), "3" to page("4", "hidden"), "4" to page("5", "b"), "5" to page("6"), "6" to page("7"), "7" to page("8"))
        val feed = feed(3)
        feed.show(listOf(Item("a")), "2")
        feed.more()
        assertEquals(listOf("a", "b"), feed.items.map { it.id })
        assertEquals("5", assertIs<Feed.Rest.More>(feed.rest).token)
        feed.more()
        assertEquals(listOf("2", "3", "4", "5", "6", "7"), asked)
        assertEquals(Feed.Rest.End, feed.rest)
    }

    @Test
    fun `an empty first page counts, and a failed one is asked for again without counting`() {
        pages = mapOf("2" to page("3"))
        val feed = feed(3)
        feed.show(emptyList(), "2")
        finish()
        val failed = assertIs<Feed.Rest.Failed>(feed.rest)
        pages = mapOf("3" to page("4"))
        failed.retry()
        finish()
        assertEquals(listOf("2", "3", "3"), asked)
        assertEquals(Feed.Rest.End, feed.rest)
    }

    @Test
    fun `without patience an empty page waits to be asked for the next`() {
        pages = mapOf("2" to page("3"))
        val feed = feed(null)
        feed.show(emptyList(), "2")
        feed.more()
        assertEquals("3", assertIs<Feed.Rest.More>(feed.rest).token)
    }

    @Test
    fun `a failed request can be caught without ending the coroutine that asked`() {
        val answer = runBlocking {
            async {
                try {
                    request { throw IOException() }
                } catch (_: IOException) {
                    "failed"
                }
            }.await()
        }
        assertEquals("failed", answer)
    }
}
