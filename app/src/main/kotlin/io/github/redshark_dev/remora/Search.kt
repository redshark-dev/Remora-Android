package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.SearchPage
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerializationException

class Search(private val youtube: YouTube) : ViewModel() {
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

    fun search(query: String) {
        videos = emptyList()
        load { youtube.search(query) }
    }

    fun more(more: Rest.More) = load { youtube.moreResults(more.token) }

    fun retry(failed: Rest.Failed) = load(failed.page)

    suspend fun suggestions(text: String) = try {
        if (text.isBlank()) emptyList() else request { youtube.suggestions(text) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }

    private fun load(page: () -> SearchPage) {
        loading?.cancel()
        rest = Rest.Loading
        loading = viewModelScope.launch {
            rest = try {
                val loaded = request(page)
                videos = (videos + loaded.videos).distinctBy { it.id }
                loaded.next?.let { Rest.More(it) } ?: Rest.End
            } catch (_: IOException) {
                Rest.Failed(R.string.no_connection, page)
            } catch (_: SerializationException) {
                Rest.Failed(R.string.search_failed, page)
            }
        }
    }

    // Waiting stops at once when cancelled, even where a blocking call ignores the interrupt.
    private suspend fun <T> request(call: () -> T): T {
        val task = viewModelScope.async(Dispatchers.IO) { runInterruptible(block = call) }
        try {
            return task.await()
        } finally {
            task.cancel()
            currentCoroutineContext().ensureActive()
        }
    }
}
