package io.github.redshark_dev.remora

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.serialization.SerializationException

class Search(private val youtube: YouTube, hides: (SearchResult) -> Boolean) : ViewModel() {
    val results = Feed(viewModelScope, R.string.search_failed, youtube::moreResults, hides)

    fun search(query: String) = results.start { youtube.search(query) }

    suspend fun suggestions(text: String) = try {
        if (text.isBlank()) emptyList() else viewModelScope.request { youtube.suggestions(text) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }
}
