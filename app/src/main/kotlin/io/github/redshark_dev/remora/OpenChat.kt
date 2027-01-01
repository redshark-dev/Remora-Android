package io.github.redshark_dev.remora

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.ChatMessage
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope

enum class ChatOrder(@param:StringRes val label: Int) {
    Top(R.string.top),
    All(R.string.all),
}

/** With fewer messages than this to come the next page loads. */
private const val MESSAGES_AHEAD = 25

/** With more messages of a running stream the oldest go. YouTube shows as many. */
private const val KEPT = 250

/** Between the requests for a running stream, unless YouTube names another time, and between 2 messages. */
private const val PAUSE_MS = 10_000L
private const val STEP_MS = 250L

/** The chat of 1 stream. Nothing is asked for before it is followed. */
sealed class OpenChat(private val start: String, @param:StringRes val name: Int, @param:DrawableRes val icon: Int, chosen: Boolean) {
    /** Shows in place of the comments. */
    var chosen by mutableStateOf(chosen)
    var order by mutableStateOf(ChatOrder.Top)
        private set
    protected var all by mutableStateOf<String?>(null)

    /** The first page brings the token of the other one. */
    val orders get() = if (all == null) listOf(ChatOrder.Top) else ChatOrder.entries
    protected val token get() = all.takeIf { order == ChatOrder.All } ?: start
    val list = LazyGridState()
    abstract var following: Boolean

    /** The newest first. */
    abstract val rows: List<ChatMessage>

    /** What the first messages wait for, another one for each try. */
    abstract val request: Any?
    abstract val failed: Feed.Rest.Failed?

    fun show(order: ChatOrder) {
        this.order = order
        back()
        load()
    }

    protected fun back() {
        following = true
        list.requestScrollToItem(0)
    }

    protected abstract fun load()
}

/** Goes up to the time of the video. */
class ChatReplay(private val youtube: YouTube, start: String, scope: CoroutineScope, chosen: Boolean) :
    OpenChat(start, R.string.chat_replay, R.drawable.ic_chat_replay, chosen) {
    override var following by mutableStateOf(true)
    var now by mutableLongStateOf(0)
        private set
    val feed = Feed(scope, R.string.loading_failed, { youtube.chat(it).messages })

    /** What was said before [feed], the newest first. */
    val earlier = Feed(scope, R.string.loading_failed, { before() })
    private val loaded by derivedStateOf { earlier.items.asReversed() + feed.items }
    private val said by derivedStateOf { loaded.binarySearch { if (it.millis <= now) -1 else 1 }.inv() }

    override val rows by derivedStateOf { loaded.subList(0, said).asReversed() }
    override val request get() = feed.request
    override val failed get() = feed.rest as? Feed.Rest.Failed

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

    private fun holds(millis: Long) = loaded.isNotEmpty() &&
        (millis >= loaded.first().millis || earlier.rest == Feed.Rest.End) &&
        (millis <= loaded.last().millis || feed.rest == Feed.Rest.End)

    override fun load() {
        earlier.show(emptyList(), "")
        feed.start {
            val chat = youtube.chat(token, now)
            all = all ?: chat.all
            chat.messages
        }
    }

    /** YouTube has no token that leads back, but sends what lies around a time. */
    private fun before(): Batch<ChatMessage> {
        val first = loaded.first()
        val known = loaded.mapTo(HashSet()) { it.id }
        val older = youtube.chat(token, first.millis).messages.items.filter { it.millis <= first.millis && it.id !in known }
        return Batch(older.asReversed(), if (older.isEmpty()) null else "")
    }
}

/** Keeps the newest messages of a stream that still runs. */
class LiveChat(private val youtube: YouTube, start: String, chosen: Boolean) : OpenChat(start, R.string.live_chat, R.drawable.ic_chat, chosen) {
    private var messages by mutableStateOf(emptyList<ChatMessage>())

    /** What shows while the user reads further up. */
    private var held by mutableStateOf<List<ChatMessage>?>(null)
    override var following
        get() = held == null
        set(on) {
            held = if (on || messages.isEmpty()) null else held ?: messages
        }
    override val rows get() = held ?: messages
    private var next: String? = start
    private var waits by mutableStateOf(true)

    /** Another one for each order and each try. */
    var attempt by mutableStateOf(Any())
        private set
    override val request get() = attempt.takeIf { waits && messages.isEmpty() }
    override var failed by mutableStateOf<Feed.Rest.Failed?>(null)
        private set

    override fun load() {
        messages = emptyList()
        next = token
        retry()
    }

    private fun retry() {
        failed = null
        waits = true
        attempt = Any()
    }

    /** Asks until it is cancelled or the stream no longer [runs]. */
    suspend fun follow(runs: () -> Boolean) = supervisorScope {
        var first = true
        while (waits || runs()) {
            val from = next ?: break
            val chat = try {
                request { youtube.liveChat(from) }
            } catch (e: IOException) {
                fail(if (e is Refused) R.string.loading_failed else R.string.no_connection)
                // It may have grown too old.
                if (e is Refused) next = token
                null
            } catch (_: IllegalArgumentException) {
                fail(R.string.loading_failed)
                null
            }
            if (chat == null) {
                delay(PAUSE_MS)
                continue
            }
            val known = messages.mapTo(HashSet()) { it.id }
            val new = chat.messages.items.filter { it.id !in known }.takeLast(KEPT)
            val pause = chat.pause?.coerceAtLeast(1_000) ?: PAUSE_MS
            // All at once the later ones would jump into the list.
            val parts = if (first || new.isEmpty()) listOf(new) else new.chunked(new.size / (pause / STEP_MS).toInt() + 1)
            if (first && following) list.requestScrollToItem(0)
            first = false
            for (part in parts) {
                messages = (part.asReversed() + messages).filterNot { it.id in chat.removed || it.channel in chat.removed }.take(KEPT)
                all = all ?: chat.all
                failed = null
                waits = false
                // Not earlier, so that whoever comes back still gets the rest.
                if (part === parts.last()) next = chat.messages.next
                delay(pause / parts.size)
            }
        }
    }

    /** The same failure again is no news. */
    private fun fail(reason: Int) {
        waits = false
        if (failed?.reason != reason) failed = Feed.Rest.Failed(reason, ::retry)
    }
}
