package io.github.redshark_dev.remora

import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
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
    private val search = Search(
        YouTube { url ->
            object : HttpURLConnection(url) {
                val body = ByteArrayOutputStream()
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = body
                override fun getResponseCode() = 200
                override fun getInputStream() = answer("$url $body").byteInputStream()
            }
        },
    )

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
        assertEquals(listOf("fast"), search.videos.map { it.id })
        release.countDown()
        finish()
        assertEquals(listOf("fast"), search.videos.map { it.id })
        assertEquals(Search.Rest.End, search.rest)
    }

    @Test
    fun `a failed page is loaded again and adds only new videos`() {
        answer = { page("a", "b", next = "2") }
        search.search("q")
        finish()

        answer = { throw IOException() }
        search.more(assertIs<Search.Rest.More>(search.rest))
        finish()
        val failed = assertIs<Search.Rest.Failed>(search.rest)
        assertEquals(listOf("a", "b"), search.videos.map { it.id })

        answer = { request ->
            assertEquals(true, """"continuation":"2"""" in request)
            """{"continuationContents":{"itemSectionContinuation":${section("b", "c")}}}"""
        }
        search.retry(failed)
        finish()
        assertEquals(listOf("a", "b", "c"), search.videos.map { it.id })
        assertEquals(Search.Rest.End, search.rest)
    }

    @Test
    fun `an answer of another shape is an error, not a crash`() {
        answer = { "{}" }
        search.search("q")
        finish()
        assertEquals(R.string.search_failed, assertIs<Search.Rest.Failed>(search.rest).reason)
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
