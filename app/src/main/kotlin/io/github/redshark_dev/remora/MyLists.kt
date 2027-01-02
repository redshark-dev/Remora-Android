package io.github.redshark_dev.remora

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.redshark_dev.remora.youtube.SearchResult
import java.text.Collator
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalMyLists = staticCompositionLocalOf<MyLists> { error("No lists") }

/** Everything kept on this device, for every screen. */
class MyLists(private val shorts: Shorts, private val named: (Kept) -> Kept, open: () -> Library) {
    val library by lazy(open)
    private val scope = MainScope()

    @OptIn(ExperimentalCoroutinesApi::class)
    val contents by lazy { snapshotFlow { shorts.on }.flatMapLatest(library::contents).map { all -> all.associateBy(Content::list) }.shared() }

    /** The last used first. */
    val own by lazy { library.own().map { all -> all.filter { it.id != Shelf.Saved.name && it.id != DOWNLOADS } }.shared() }

    val playlists by lazy { library.playlists().shared() }

    /** What the sheet "Save to" is open for. */
    var asked by mutableStateOf<Listed?>(null)
        private set

    private fun <T> Flow<T>.shared() = stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    fun write(change: Library.() -> Unit) {
        scope.launch(storage) { library.change() }
    }

    fun edit(list: String, how: OwnList.() -> OwnList) = write { edit(list, how) }

    /** In the order of the [list]. */
    fun videos(list: String) = combine(library.videos(list), order(list), shorts.changes) { videos, order, _ -> videos.filterNot { shorts.hides(it.video, it.short) }.map(named).arranged(order) }
        .flowOn(Dispatchers.Default)

    fun order(list: String) = library.own().map { all -> all.find { it.id == list }?.order ?: ListOrder.Latest }.distinctUntilChanged()

    fun ask(ids: List<String>, videos: () -> List<Kept>) {
        forgetAsked()
        asked = Listed(library, scope, ids, videos)
    }

    fun forgetAsked() {
        asked?.forget()
        asked = null
    }

    /** With the video of [listed] in it. */
    fun create(name: String, listed: Listed? = null) {
        val list = OwnList(UUID.randomUUID().toString(), name, System.currentTimeMillis())
        write { put(list) }
        listed?.run { change(lists.orEmpty() + list.id) }
    }

    /** Saving a video and choosing its lists. One taken out of Saved can [stay] there until the list closes. */
    fun actions(id: String, stay: Boolean = false, video: () -> Kept) = listOf(
        SwipeAction(R.string.saved, {
            val lists by remember(id) { library.lists(listOf(id)) }.collectAsState(emptyList())
            if (Shelf.Saved.name in lists) R.drawable.ic_saved else R.drawable.ic_save
        }) {
            val kept = video()
            write { if (stay) mark(Shelf.Saved.name, listOf(id), contains(id, Shelf.Saved.name)) else toggle(kept, Shelf.Saved.name, System.currentTimeMillis()) }
        },
        SwipeAction(R.string.list, { R.drawable.ic_folder }) { ask(listOf(id)) { listOf(video()) } },
    )
}

/** Videos and the lists all of them are on. The lists change at the tap and are stored after it. */
class Listed(private val library: Library, private val scope: CoroutineScope, val ids: List<String>, val videos: () -> List<Kept>) {
    /** Unknown until storage has answered. */
    var lists by mutableStateOf<Set<String>?>(null)
        private set
    private var writes = 0
    private val watching = scope.launch { library.lists(ids).collect { if (writes == 0) lists = it.toSet() } }

    fun change(now: Set<String>) {
        val before = lists ?: return
        lists = now
        writes++
        val videos = videos()
        scope.launch {
            withContext(storage) { library.change(videos, now - before, before - now, System.currentTimeMillis()) }
            writes--
        }
    }

    fun tap(shelf: Shelf) {
        val shelves = lists?.shelves() ?: return
        change(lists.orEmpty() - shelves.names() + shelves.tapped(shelf).names())
    }

    fun forget() = watching.cancel()
}

fun Set<String>.shelves() = Shelf.entries.filterTo(mutableSetOf<Shelf>()) { it.name in this }.toSet()

private fun Set<Shelf>.names() = map { it.name }.toSet()

/** Its list and since when it is on it are set when it is put there. */
fun SearchResult.kept(author: String?) =
    Kept(id, "", title, channel ?: author.orEmpty(), secondsOf(length), thumbnail, 0, age?.let(::millisOf)?.let { System.currentTimeMillis() - it }, short = short, channelId = channelId)

/** What a link tells about a video. */
fun linked(id: String) = SearchResult(id, "", null, null, null, null, null)

/** Without the views, which are out of date after some weeks. */
fun Kept.result() = SearchResult(video, title, channel, null, published?.let { age(System.currentTimeMillis() - it) }, clock(seconds * 1_000).takeIf { seconds > 0 }, thumbnail, channelId = channelId, short = short)

fun List<Kept>.arranged(order: ListOrder) = when (order) {
    ListOrder.Mine -> sortedBy(Kept::position)
    ListOrder.Latest -> sortedByDescending(Kept::since)
    ListOrder.Oldest -> sortedBy(Kept::since)
    ListOrder.Title -> sortedWith(compareBy(Collator.getInstance(), Kept::title))
    ListOrder.Channel -> sortedWith(compareBy(Collator.getInstance(), Kept::channel))
    ListOrder.Length -> sortedBy(Kept::seconds)
}

/** Those with every word of the query, in any order. */
fun <T> List<T>.matching(query: CharSequence, text: (T) -> String): List<T> {
    val words = query.split(' ')
    return filter { item -> text(item).let { text -> words.all { text.contains(it, ignoreCase = true) } } }
}

/** 0 if the length of one is unknown. */
fun <T> List<T>.length(of: (T) -> Long?): Long = sumOf { of(it) ?: return 0L }

/** The other way round of [clock], 0 for a word such as "Live". */
fun secondsOf(clock: String?): Long = clock.orEmpty().split(':').fold(0L) { all, part -> all * 60 + (part.toLongOrNull() ?: return 0) }

/** Null when no length is known. */
fun duration(seconds: Long?): String? {
    if (seconds == null || seconds == 0L) return null
    val minutes = (seconds / 60).coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}
