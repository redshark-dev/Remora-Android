package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.Channel
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.PlaylistPage
import io.github.redshark_dev.remora.youtube.Post
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.UPCOMING
import io.github.redshark_dev.remora.youtube.Upload
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException

/** Counted once and off the main thread, because there may be thousands. [all] includes the ones just left. */
class Channels(val all: List<SubscribedChannel>) {
    val subscribed = all.count { it.left == null }
    val pictured = all.asSequence().filter { it.left == null }.sortedBy { it.picture == null }.take(3).toList()
}

/** Loads the new videos of the subscribed channels into the storage. */
class News(private val youtube: YouTube, private val subscriptions: Subscriptions, private val posts: PostTaps, private val shorts: Shorts, private val watched: () -> Set<String>) : ViewModel() {
    /** What the videos wait for, another one for each try. */
    var loading by mutableStateOf<Any?>(null)
        private set
    private var job: Job? = null
    /** Channels whose videos did not load. */
    var failed by mutableStateOf(emptySet<String>())
        private set
    /** Until the user has seen it. */
    var failure by mutableStateOf<Failure?>(null)
    /** Kept here because a saved one only knows its place by number, which new videos shift. */
    val list = LazyGridState()
    /** As of the last load, so that no video leaves while somebody looks. */
    private val hidden = MutableStateFlow<Set<String>?>(null)
    val videos = combine(subscriptions.newVideos().slowly(), hidden.filterNotNull(), shorts.changes) { all, hidden, _ ->
        val now = System.currentTimeMillis()
        all.filterNot { it.video in hidden || shorts.hides(it.video, it.short) }.map { it.result(now) }
    }.flowOn(Dispatchers.Default)
    val channels = subscriptions.channels().slowly().map(::Channels).flowOn(Dispatchers.Default)
    /** Kept here so it is still open after a video. */
    var channel by mutableStateOf<OpenChannel?>(null)
        private set
    var openList by mutableStateOf<OpenList?>(null)
        private set
    /** What a tap in the open overview changed, ahead of the storage. */
    private val tapped = mutableStateMapOf<String, Boolean>()

    // Its own threads: feeds that hang must not take the ones a search needs.
    private val threads = Dispatchers.IO.limitedParallelism(8)

    /** [name] is set when it is only 1 channel. */
    class Failure(val channels: Int, val name: String?, val offline: Boolean)

    /** YouTube itself makes a feed only every 15 minutes. A channel that keeps failing is told once. */
    fun refresh() = load(failed) { subscriptions.loadedUntil(System.currentTimeMillis() - 15 * MINUTE) }

    fun reload() = load { subscriptions.loadedUntil(Long.MAX_VALUE) }

    fun retry() {
        val again = failed
        load { subscriptions.loadedUntil(Long.MAX_VALUE).filter(again::contains) }
    }

    fun startOver() {
        job?.cancel()
        loading = null
        reload()
    }

    fun subscribed(channel: String, stored: SubscribedChannel?) = tapped[channel] ?: (stored != null && stored.left == null)

    fun subscribe(channel: String, name: String, on: Boolean) {
        tapped[channel] = on
        viewModelScope.launch(storage) { subscriptions.subscribe(channel, name, on) }
    }

    fun open(channel: SubscribedChannel) {
        Steps.add(Step.ChannelOpened)
        this.channel = OpenChannel(youtube, posts, shorts, viewModelScope, channel.channel, channel.name, channel.picture)
    }

    fun open(owner: Owner, post: Post? = null) {
        Steps.add(Step.ChannelOpened)
        channel = OpenChannel(youtube, posts, shorts, viewModelScope, owner.id, owner.name, owner.picture, linked = post)
    }

    fun open(list: String) {
        Steps.add(Step.ListOpened)
        openList = OpenList(list)
    }

    fun open(playlist: KeptPlaylist, page: PlaylistPage? = null) {
        Steps.add(Step.ListOpened)
        openList = openPlaylist(youtube, shorts, viewModelScope, playlist, page)
    }

    fun closeList() {
        openList = null
    }

    fun closeChannel() {
        channel = null
    }

    /** The ones left just now stay, so a tap by mistake can be taken back. */
    fun forgetLeft() {
        tapped.clear()
        viewModelScope.launch(storage) { subscriptions.removeLeftBefore(System.currentTimeMillis() - MINUTE) }
    }

    private fun load(told: Set<String> = emptySet(), channels: () -> List<String>) {
        if (loading != null) return
        loading = Any()
        job = viewModelScope.launch {
            hidden.value = withContext(threads) { watched() }
            val outcomes = withContext(threads) { channels() }.map { async { it to runInterruptible(threads) { subscriptions.load(it, youtube) } } }.awaitAll()
            failed = outcomes.mapNotNullTo(mutableSetOf()) { (channel, outcome) -> channel.takeIf { outcome != Outcome.Loaded } }
            val untold = failed - told
            if (untold.isNotEmpty()) {
                val name = untold.singleOrNull()?.let { withContext(threads) { subscriptions.subscription(it)?.name } }
                failure = Failure(untold.size, name, outcomes.all { it.second == Outcome.Unreachable })
            }
            loading = null
        }
    }
}

enum class Outcome { Loaded, Refused, Unreachable }

/** Loads the new videos of a [channel] into the storage. */
fun Subscriptions.load(channel: String, youtube: YouTube): Outcome {
    val uploads = try {
        youtube.uploads(channel)
    } catch (_: Refused) {
        return Outcome.Refused
    } catch (_: IOException) {
        return Outcome.Unreachable
    } catch (_: SAXException) {
        return Outcome.Refused
    }
    val known = newVideos(channel).associateBy { it.video }
    fun settled(id: String) = known[id]?.length?.first()?.isDigit() == true
    val complete = uploads.all { it.short || settled(it.id) } && subscription(channel)?.picture != null
    val page = if (complete) null else orElse(null) { youtube.channel(channel) }
    val videos = uploads.map {
        val old = known[it.id]
        val start = if (page == null || settled(it.id)) old?.start else orElse(old?.start) { youtube.startOf(it, page) }
        val length = page?.lengths?.get(it.id) ?: if (start != null) UPCOMING else old?.length?.takeIf { page == null || it != UPCOMING }
        NewVideo(it.id, channel, it.title, it.published, it.short, length, page?.views?.get(it.id) ?: it.views?.let(::views), start)
    }
    replace(channel, videos, System.currentTimeMillis(), page?.picture, page?.name)
    return Outcome.Loaded
}

private fun <T> orElse(other: T, ask: () -> T) = try {
    ask()
} catch (_: IOException) {
    other
} catch (_: IllegalArgumentException) {
    other
}

/** The page of a channel leaves out planned streams. Only that nobody has seen them yet gives them away. */
fun YouTube.startOf(upload: Upload, page: Channel) =
    if (upload.id in page.lengths || upload.short || (upload.views ?: 0) > 0) page.starts[upload.id] else facts(upload.id)?.start

/** Every channel that loads changes the storage; reading it again each time would never end with thousands of them. */
private fun <T> Flow<T>.slowly() = transform {
    emit(it)
    delay(500)
}.distinctUntilChanged()

fun NewVideoOfChannel.result(now: Long) = SearchResult(video, title, name, views, if (length == UPCOMING) null else age(now - published), length, thumbnail(video), picture, channel, short, start)

/** Worded like the views YouTube tells elsewhere. What has yet to start has none. */
fun views(count: Long) = if (count == 0L) null else "${compact(count)} ${if (count == 1L) "view" else "views"}"

/** Unlike the sharper pictures this one exists for every new video. */
fun thumbnail(video: String) = "https://i.ytimg.com/vi_webp/$video/sddefault.webp"

/** Old videos have no WebP in this size. */
fun smallThumbnail(video: String) = "https://i.ytimg.com/vi/$video/mqdefault.jpg"

const val MINUTE = 60_000L
const val HOUR = 60 * MINUTE
const val DAY = 24 * HOUR

/** From when on YouTube counts in a unit, and how long it is. */
private enum class Span(val from: Long, val length: Long) {
    Second(0, 1_000),
    Minute(0, MINUTE),
    Hour(HOUR, HOUR),
    Day(DAY, DAY),
    Week(14 * DAY, 7 * DAY),
    Month(30 * DAY, 30 * DAY),
    Year(365 * DAY, 365 * DAY),
}

/** Worded and rounded as YouTube does it for the other lists. */
fun age(millis: Long): String {
    val span = Span.entries.last { millis >= it.from || it == Span.Minute }
    val unit = span.name.lowercase()
    val whole = (millis / span.length).coerceAtLeast(1)
    return if (whole == 1L) "1 $unit" else "$whole ${unit}s"
}

/** The other way round, as exact as the words are. `null` for what is no age. */
fun millisOf(age: String): Long? {
    val (count, unit) = Regex("""(\d+) (\w+?)s?""").matchEntire(age)?.destructured ?: return null
    return Span.entries.find { it.name.equals(unit, true) }?.let { count.toLong() * it.length }
}
