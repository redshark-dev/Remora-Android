package io.github.redshark_dev.remora

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlinx.coroutines.flow.first

/** The Shorts somebody swipes through: those of the [videos] that [opened] was tapped among and of what their [feed] still loads, in that order. */
class Reel(opened: String, private val videos: List<SearchResult>, private val feed: Feed<SearchResult>? = null, private val named: (SearchResult) -> SearchResult = { it }) {
    private val all by derivedStateOf { (videos + feed?.items.orEmpty()).distinctBy { it.id } }

    /** Most lists do not tell which of their videos are Shorts. */
    private var told by mutableStateOf(mapOf(opened to true))
    private var broken by mutableStateOf(false)
    val failed get() = broken || feed?.rest is Feed.Rest.Failed

    private fun SearchResult.known() = if (short) true else told[id] ?: if (title.isEmpty() || secondsOf(length) in 1..LONGEST) null else false

    /** The first one in this direction that may be a Short. */
    private fun beside(id: String, step: Int): SearchResult? {
        var at = all.indexOfFirst { it.id == id }
        if (at < 0) return null
        do at += step while (all.getOrNull(at)?.known() == false)
        return all.getOrNull(at)
    }

    private fun SearchResult.ifShort() = if (known() == true) named(this).copy(short = true) else null

    fun after(id: String) = beside(id, 1)?.ifShort()

    fun before(id: String) = beside(id, -1)?.ifShort()

    /** Finds the 3 after this one and the one before it, as far as [isShort] and the next pages have to tell. */
    suspend fun look(id: String, isShort: suspend (String) -> Boolean) {
        broken = false
        (feed?.rest as? Feed.Rest.Failed)?.retry?.invoke()
        try {
            ahead(id, isShort)
            tell(id, -1, isShort)
            val next = after(id) ?: return
            ahead(next.id, isShort)
            after(next.id)?.let { ahead(it.id, isShort) }
        } catch (_: IOException) {
            broken = true
        } catch (_: IllegalArgumentException) {
            broken = true
        }
    }

    private suspend fun ahead(id: String, isShort: suspend (String) -> Boolean) {
        var pages = 0
        while (!tell(id, 1, isShort) && feed != null) {
            val rest = snapshotFlow { feed.rest }.first { it !is Feed.Rest.Loading }
            if (beside(id, 1) != null) continue
            if (rest !is Feed.Rest.More || pages++ == PATIENCE) return
            feed.more(rest)
        }
    }

    private suspend fun tell(id: String, step: Int, isShort: suspend (String) -> Boolean): Boolean {
        while (true) {
            val maybe = beside(id, step) ?: return false
            if (maybe.known() == true) return true
            told = told + (maybe.id to isShort(maybe.id))
        }
    }

    private companion object {
        const val LONGEST = 180

        /** So many pages without a Short, and the swipe ends there. */
        const val PATIENCE = 3
    }
}
