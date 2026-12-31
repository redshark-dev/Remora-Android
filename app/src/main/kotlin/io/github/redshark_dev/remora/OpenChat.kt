package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.ChatMessage
import io.github.redshark_dev.remora.youtube.YouTube
import kotlinx.coroutines.CoroutineScope

enum class ChatOrder(@param:StringRes val label: Int) {
    Top(R.string.top),
    All(R.string.all),
}

/** With fewer messages than this to come the next page loads. */
private const val MESSAGES_AHEAD = 25

/** The chat of 1 past stream, up to the time of the video. Nothing is asked for before [follow]. */
class OpenChat(private val youtube: YouTube, private val start: String, scope: CoroutineScope, chosen: Boolean) {
    /** Shows in place of the comments. */
    var chosen by mutableStateOf(chosen)
    var order by mutableStateOf(ChatOrder.Top)
        private set
    private var all by mutableStateOf<String?>(null)

    /** The first page brings the token of the other one. */
    val orders get() = if (all == null) listOf(ChatOrder.Top) else ChatOrder.entries
    val list = LazyGridState()
    var following by mutableStateOf(true)
    var now by mutableLongStateOf(0)
        private set
    val feed = Feed(scope, R.string.loading_failed, { youtube.chat(it).messages })

    /** What was said before [feed], the newest first. */
    val earlier = Feed(scope, R.string.loading_failed, { before() })
    private val loaded by derivedStateOf { earlier.items.asReversed() + feed.items }
    private val said by derivedStateOf { loaded.binarySearch { if (it.millis <= now) -1 else 1 }.inv() }

    /** The newest first. */
    val rows by derivedStateOf { loaded.subList(0, said).asReversed() }

    /** The video is at [millis]. */
    fun follow(millis: Long) {
        val jumped = feed.rest == null || millis !in now - 1_000..now + 5_000
        now = millis
        if (jumped) {
            back()
            if (!holds(millis)) load()
        }
        val rest = feed.rest
        if (rest is Feed.Rest.More && loaded.size - said < MESSAGES_AHEAD) feed.more(rest)
    }

    fun show(order: ChatOrder) {
        this.order = order
        back()
        load()
    }

    private fun back() {
        following = true
        list.requestScrollToItem(0)
    }

    private fun holds(millis: Long) = loaded.isNotEmpty() &&
        (millis >= loaded.first().millis || earlier.rest == Feed.Rest.End) &&
        (millis <= loaded.last().millis || feed.rest == Feed.Rest.End)

    private fun load() {
        earlier.show(emptyList(), "")
        feed.start {
            val chat = youtube.chat(all.takeIf { order == ChatOrder.All } ?: start, now)
            all = all ?: chat.all
            chat.messages
        }
    }

    /** YouTube has no token that leads back, but sends what lies around a time. */
    private fun before(): Batch<ChatMessage> {
        val first = loaded.first()
        val known = loaded.mapTo(HashSet()) { it.id }
        val older = youtube.chat(all.takeIf { order == ChatOrder.All } ?: start, first.millis).messages.items.filter { it.millis <= first.millis && it.id !in known }
        return Batch(older.asReversed(), if (older.isEmpty()) null else "")
    }
}
