package io.github.redshark_dev.remora

import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class SearchTest {
    private var answer: (String) -> String = { throw IOException() }
    private val search by lazy { Search(youtube { answer(it) }) { false } }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a hanging search neither blocks nor changes the next one`() {
        val hanging = CountDownLatch(2)
        val release = CountDownLatch(1)
        answer = { request ->
            if ("slow" in request) {
                hanging.countDown()
                while (release.count > 0) {
                    try {
                        release.await()
                    } catch (_: InterruptedException) {
                        // Sockets ignore the interrupt as well.
                    }
                }
                throw IOException()
            }
            page("fast")
        }
        val suggestions = search.viewModelScope.launch { search.suggestions("slow") }
        search.search("slow")
        hanging.await()
        suggestions.cancel()
        assertTrue(suggestions.isCompleted)
        search.search("quick")
        val quick = search.viewModelScope.coroutineContext.job.children.last()
        runBlocking { quick.join() }
        assertEquals(listOf("fast"), search.results.items.map { it.id })
        release.countDown()
        finish()
        assertEquals(listOf("fast"), search.results.items.map { it.id })
        assertEquals(Feed.Rest.End, search.results.rest)
    }

    @Test
    fun `shapes stand from the search until videos, nothing or an error came, and anew for each try`() {
        val waited = mutableListOf<Any?>()
        for (outcome in listOf({ page() }, { throw IOException() }, { page("a", next = "2") })) {
            val release = CountDownLatch(1)
            answer = {
                release.await()
                outcome()
            }
            search.search("q")
            waited += search.results.request
            release.countDown()
            finish()
            assertEquals(null, search.results.request)
        }
        assertEquals(3, waited.filterNotNull().distinct().size)
    }

    @Test
    fun `a failed page is loaded again and adds only new videos`() {
        answer = { page("a", "b", next = "2") }
        search.search("q")
        finish()

        answer = { throw IOException() }
        search.results.more(assertIs<Feed.Rest.More>(search.results.rest))
        finish()
        val failed = assertIs<Feed.Rest.Failed>(search.results.rest)
        assertEquals(listOf("a", "b"), search.results.items.map { it.id })

        answer = { request ->
            assertEquals(true, """"continuation":"2"""" in request)
            """{"continuationContents":{"itemSectionContinuation":${section("b", "c")}}}"""
        }
        failed.retry()
        finish()
        assertEquals(listOf("a", "b", "c"), search.results.items.map { it.id })
        assertEquals(Feed.Rest.End, search.results.rest)
    }

    @Test
    fun `an answer of another shape is an error, not a crash`() {
        answer = { "{}" }
        search.search("q")
        finish()
        assertEquals(R.string.search_failed, assertIs<Feed.Rest.Failed>(search.results.rest).reason)
    }

    @Test
    fun `the same search again only moves to the front, and the oldest leaves`() {
        assertEquals(listOf("ÄPFEL", "b"), listOf("b", "Äpfel").led("ÄPFEL"))
        val full = List(100) { "$it" }
        assertEquals(listOf("new") + full.dropLast(1), full.led("new"))
    }

    @Test
    fun `offers own searches next to the field and none twice`() {
        val mine = listOf("Lofi", "cats", "lofi jazz", "jazz lofi", "lofi beats", "lofi girl")
        fun told(typed: String, mine: List<String>, theirs: List<String>) = offers(typed, mine, theirs).map { if (it.mine) "*${it.text}" else it.text }
        assertEquals(mine.map { "*$it" }, told("", mine, listOf("late")))
        assertEquals(listOf("*lofi jazz", "*jazz lofi", "*lofi beats", "lofi rain"), told("lofi", mine, listOf("lofi", "LOFI jazz", "lofi rain")))
        assertEquals(listOf("lofi", "lofi rain"), told("lo", emptyList(), listOf("lofi", "lofi rain")))
    }

    private fun finish() = runBlocking { search.viewModelScope.coroutineContext.job.children.toList().joinAll() }

    private fun page(vararg ids: String, next: String? = null) =
        """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":${section(*ids, next = next)}}]}}}"""

    private fun section(vararg ids: String, next: String? = null): String {
        val videos = ids.joinToString { """{"compactVideoRenderer":{"videoId":"$it","title":{"runs":[{"text":"T"}]}}}""" }
        val token = next?.let { """{"nextContinuationData":{"continuation":"$it"}}""" }.orEmpty()
        return """{"contents":[$videos],"continuations":[$token]}"""
    }
}
