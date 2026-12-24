package io.github.redshark_dev.remora

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import kotlinx.serialization.SerializationException

class Search(private val youtube: YouTube) : ViewModel() {
    val results = Feed(viewModelScope, R.string.search_failed, youtube::moreResults)

    fun search(query: String) = results.start { youtube.search(query) }

    suspend fun suggestions(text: String) = try {
        if (text.isBlank()) emptyList() else viewModelScope.request { youtube.suggestions(text) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }
}
