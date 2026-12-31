package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.Comment
import io.github.redshark_dev.remora.youtube.Comments
import io.github.redshark_dev.remora.youtube.PostComments
import io.github.redshark_dev.remora.youtube.YouTube
import kotlinx.coroutines.CoroutineScope

enum class CommentOrder(@param:StringRes val label: Int) {
    Top(R.string.top),
    Newest(R.string.newest),
}

/** Replies stand below their comment, each in a row of its own. */
sealed interface CommentRow {
    val key: String

    data class Said(val comment: Comment, val unfolded: Boolean) : CommentRow {
        override val key get() = comment.id
    }

    data class Reply(val comment: Comment, val last: Boolean) : CommentRow {
        override val key get() = comment.id
    }

    /** Leads to more [replies] of the comment. */
    data class More(val comment: Comment, val replies: Feed<Comment>) : CommentRow {
        override val key get() = "more ${comment.id}"
    }
}

/** The comments of 1 video or post. None are asked for before [show]. [page] and [token] block. */
class OpenComments(val count: String, private val scope: CoroutineScope, private val page: (token: String) -> Batch<Comment>, private val token: (CommentOrder) -> String) {
    var order by mutableStateOf(CommentOrder.Top)
        private set
    private val feeds = CommentOrder.entries.associateWith { Feed(scope, R.string.loading_failed, page) }
    val feed get() = feeds.getValue(order)
    private val lists = CommentOrder.entries.associateWith { LazyGridState() }
    val list get() = lists.getValue(order)
    private val replies = mutableMapOf<String, Feed<Comment>>()
    private var unfolded by mutableStateOf(emptySet<String>())

    val rows by derivedStateOf {
        feed.items.flatMap { comment ->
            val below = replies[comment.id].takeIf { comment.id in unfolded } ?: return@flatMap listOf<CommentRow>(CommentRow.Said(comment, false))
            val more = below.rest != Feed.Rest.End
            buildList {
                add(CommentRow.Said(comment, true))
                below.items.mapIndexedTo(this) { index, reply -> CommentRow.Reply(reply, !more && index == below.items.lastIndex) }
                if (more) add(CommentRow.More(comment, below))
            }
        }
    }

    fun show(order: CommentOrder = this.order) {
        this.order = order
        if (feed.rest != null) return
        feed.start { page(token(order)) }
    }

    /** Shows the replies to a comment or hides them again. */
    fun fold(comment: Comment) {
        val token = comment.token ?: return
        if (comment.id !in replies) replies[comment.id] = Feed(scope, R.string.loading_failed, page).apply { start { page(token) } }
        if (comment.id in unfolded) unfolded -= comment.id else unfolded += comment.id
    }
}

fun ofVideo(youtube: YouTube, start: Comments, scope: CoroutineScope) = OpenComments(start.count, scope, youtube::comments) {
    when (it) {
        CommentOrder.Top -> start.top
        CommentOrder.Newest -> start.newest
    }
}

fun ofPost(youtube: YouTube, start: PostComments, scope: CoroutineScope): OpenComments {
    val top by lazy { youtube.topOfPost(start.page) }
    return OpenComments(start.count, scope, youtube::postComments) {
        when (it) {
            CommentOrder.Top -> top
            CommentOrder.Newest -> youtube.newestOfPost(top)
        }
    }
}
