package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.SearchPage
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** A list of videos that loads page by page. */
class Feed(private val scope: CoroutineScope, @param:StringRes private val failure: Int, private val next: (token: String) -> SearchPage) {
    var videos by mutableStateOf(emptyList<SearchResult>())
        private set
    var rest by mutableStateOf<Rest?>(null)
        private set
    private var loading: Job? = null

    /** What follows the loaded videos. */
    sealed interface Rest {
        data object Loading : Rest
        data object End : Rest
        class More(val token: String) : Rest
        class Failed(@param:StringRes val reason: Int, val page: () -> SearchPage) : Rest
    }

    fun start(first: () -> SearchPage) {
        videos = emptyList()
        load(first)
    }

    fun more(more: Rest.More) = load { next(more.token) }

    fun retry(failed: Rest.Failed) = load(failed.page)

    private fun load(page: () -> SearchPage) {
        loading?.cancel()
        rest = Rest.Loading
        loading = scope.launch {
            rest = try {
                val loaded = scope.request(page)
                videos = (videos + loaded.videos).distinctBy { it.id }
                loaded.next?.let { Rest.More(it) } ?: Rest.End
            } catch (_: IOException) {
                Rest.Failed(R.string.no_connection, page)
            } catch (_: IllegalArgumentException) {
                Rest.Failed(failure, page)
            }
        }
    }
}

/** Waiting stops at once when cancelled, even where a blocking call ignores the interrupt. */
suspend fun <T> CoroutineScope.request(call: () -> T): T {
    val task = async(Dispatchers.IO) { runInterruptible(block = call) }
    try {
        return task.await()
    } finally {
        task.cancel()
    }
}
