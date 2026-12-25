package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.SearchResult
import java.text.Collator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A video and the lists it is on. They change at the tap and are stored after it. */
class Listed(private val library: Library, private val scope: CoroutineScope, val id: String, private val video: () -> Kept) {
    /** Unknown until storage has answered. */
    var lists by mutableStateOf<Set<String>?>(null)
        private set
    private var writes = 0
    private val watching = scope.launch { library.lists(id).collect { if (writes == 0) lists = it.toSet() } }

    fun change(now: Set<String>) {
        val before = lists ?: return
        lists = now
        writes++
        val video = video()
        scope.launch {
            withContext(storage) { library.change(video, now - before, before - now, System.currentTimeMillis()) }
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
    Kept(id, "", title, channel ?: author.orEmpty(), secondsOf(length), thumbnail, 0, age?.let(::millisOf)?.let { System.currentTimeMillis() - it })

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

/** The other way round of [clock], 0 for a word such as "LIVE". */
fun secondsOf(clock: String?): Long = clock.orEmpty().split(':').fold(0L) { all, part -> all * 60 + (part.toLongOrNull() ?: return 0) }

fun duration(seconds: Long): String {
    val minutes = (seconds / 60).coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}
