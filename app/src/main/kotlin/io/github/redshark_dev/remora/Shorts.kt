package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Which videos no screen shows, since they are Shorts. [known] tells those the storage knows. */
class Shorts(private val settings: LiveSettings, private val scope: CoroutineScope = MainScope(), private val known: () -> Flow<List<String>>) {
    val on get() = settings[Switch.HideShorts]

    /** Empty while they show. Before the storage has answered the app draws nothing. */
    var hidden by mutableStateOf<Set<String>?>(null)
        private set
    val changes = snapshotFlow { hidden }.filterNotNull()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun load() {
        scope.launch {
            snapshotFlow { settings.known to on }.filter { it.first }
                .flatMapLatest { (_, on) -> if (on) known().map { it.toSet() } else flowOf(emptySet()) }
                .distinctUntilChanged().collect { hidden = it }
        }
    }

    fun hides(video: String, short: Boolean) = on && (short || video in hidden.orEmpty())

    fun hides(video: SearchResult) = hides(video.id, video.short)
}
