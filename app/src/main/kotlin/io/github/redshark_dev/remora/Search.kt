package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.serialization.SerializationException

/** Leaves whatever is open and searches. */
val LocalSearchFor = staticCompositionLocalOf<(String) -> Unit> { error("No search") }

class Search(private val youtube: YouTube, hides: (SearchResult) -> Boolean) : ViewModel() {
    val results = Feed(viewModelScope, R.string.search_failed, youtube::moreResults, hides)

    fun search(query: String) = results.start { youtube.search(query) }

    /** What was tapped elsewhere, until the screen searches for it. */
    var asked by mutableStateOf<String?>(null)

    suspend fun suggestions(text: String) = try {
        if (text.isBlank()) emptyList() else viewModelScope.request { youtube.suggestions(text) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }
}
