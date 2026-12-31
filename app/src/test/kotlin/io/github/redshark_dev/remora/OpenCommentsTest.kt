package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Comments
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

@OptIn(ExperimentalCoroutinesApi::class)
class OpenCommentsTest {
    private val requests = ConcurrentLinkedQueue<String>()
    private var offline = false
    private val scope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
    private val youtube = youtube { request ->
        val token = request.substringAfter("\"continuation\":\"").substringBefore('"')
        requests += token
        if (offline) throw IOException()
        when (token) {
            "top" -> page(listOf("a", "b"), replies = "replies")
            "newest" -> page(listOf("b"))
            "replies" -> page(listOf("a1", "a2"), next = "replies 2")
            else -> page(listOf("a3"))
        }
    }
    private val comments = OpenComments(youtube, Comments("2", "top", "newest"), scope)

    private fun page(ids: List<String>, replies: String? = null, next: String? = null): String {
        fun following(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""
        val items = ids.map { id ->
            """{"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentId":"$id"}},
            "replies":{"commentRepliesRenderer":{"contents":[${replies?.let(::following).orEmpty()}]}}}}"""
        } + listOfNotNull(next?.let(::following))
        val contents = ids.map { """{"payload":{"commentEntityPayload":{"properties":{"commentId":"$it"}}}}""" }
        return """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":$items}}],
            "frameworkUpdates":{"entityBatchUpdate":{"mutations":$contents}}}"""
    }

    private fun rows() = runBlocking { scope.coroutineContext.job.children.toList().joinAll() }.let {
        comments.rows.map {
            when (it) {
                is CommentRow.Said -> it.comment.id + if (it.unfolded) " open" else ""
                is CommentRow.Reply -> it.comment.id + if (it.last) " last" else ""
                is CommentRow.More -> "more"
            }
        }
    }

    private fun comment() = assertIs<CommentRow.Said>(comments.rows.first()).comment

    @Test
    fun `an order loads when it is first shown and keeps its comments`() {
        assertEquals(emptyList(), requests.toList())
        comments.show()
        assertEquals(listOf("a", "b"), rows())
        comments.show(CommentOrder.Newest)
        assertEquals(listOf("b"), rows())
        comments.show(CommentOrder.Top)
        assertEquals(listOf("a", "b"), rows())
        assertEquals(listOf("top", "newest"), requests.toList())
    }

    @Test
    fun `replies unfold below their comment, load page by page and stay loaded`() {
        comments.show()
        rows()
        comments.fold(comment())
        assertEquals(listOf("a open", "a1", "a2", "more", "b"), rows())
        val more = assertIs<CommentRow.More>(comments.rows[3]).replies
        more.more(assertIs<Feed.Rest.More>(more.rest))
        assertEquals(listOf("a open", "a1", "a2", "a3 last", "b"), rows())
        comments.fold(comment())
        assertEquals(listOf("a", "b"), rows())
        comments.fold(comment())
        assertEquals(listOf("a open", "a1", "a2", "a3 last", "b"), rows())
        assertEquals(listOf("top", "replies", "replies 2"), requests.toList())
    }

    @Test
    fun `replies that fail leave the comments and can be asked for again`() {
        comments.show()
        rows()
        offline = true
        comments.fold(comment())
        assertEquals(listOf("a open", "more", "b"), rows())
        offline = false
        assertIs<Feed.Rest.Failed>(assertIs<CommentRow.More>(comments.rows[1]).replies.rest).retry()
        assertEquals(listOf("a open", "a1", "a2", "more", "b"), rows())
    }
}
