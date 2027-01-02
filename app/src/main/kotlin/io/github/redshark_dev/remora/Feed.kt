package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.Entry
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** A list that loads page by page. A page that brings nothing to see is followed by the next one at once, until there were [patience] of them in a row. Without it whoever shows the list asks for each page. */
class Feed<T : Entry>(
    private val scope: CoroutineScope,
    @param:StringRes private val failure: Int,
    private val next: (token: String) -> Batch<T>,
    private val hides: (T) -> Boolean = { false },
    private val patience: Int? = null,
) {
    var all by mutableStateOf(emptyList<T>())
        private set

    /** What of [all] the user gets to see. */
    val items by derivedStateOf { all.filterNot(hides) }
    var rest by mutableStateOf<Rest?>(null)
        private set
    private var loading: Job? = null

    /** What the first items wait for, another one for each try. */
    val request get() = if (items.isNotEmpty() || rest is Rest.End || rest is Rest.Failed) null else rest ?: this

    /** What follows the loaded items. */
    sealed interface Rest {
        class Loading(val retry: () -> Unit) : Rest
        data object End : Rest
        class More(val token: String) : Rest
        class Failed(@param:StringRes val reason: Int, val retry: () -> Unit) : Rest
    }

    fun start(first: () -> Batch<T>) {
        all = emptyList()
        load(page = first)
    }

    fun show(shown: List<T>, next: String?) {
        loading?.cancel()
        all = emptyList()
        add(Batch(shown, next))
    }

    fun clear() {
        loading?.cancel()
        all = emptyList()
        rest = null
    }

    fun more(more: Rest.More) = load { next(more.token) }

    private fun load(empty: Int = 0, page: () -> Batch<T>) {
        loading?.cancel()
        rest = Rest.Loading { load(empty, page) }
        loading = scope.launch {
            try {
                add(scope.request(page), empty)
            } catch (_: IOException) {
                rest = Rest.Failed(R.string.no_connection) { load(empty, page) }
            } catch (_: IllegalArgumentException) {
                rest = Rest.Failed(failure) { load(empty, page) }
            }
        }
    }

    /** [empty] pages before this one brought nothing. */
    private fun add(page: Batch<T>, empty: Int = 0) {
        val before = items.size
        all = (all + page.items).distinctBy { it.id }
        val token = page.next
        val nothing = if (items.size > before) 0 else empty + 1
        when {
            token == null || nothing == patience -> rest = Rest.End
            nothing == 0 || patience == null -> rest = Rest.More(token)
            else -> load(nothing) { next(token) }
        }
    }
}

/** Waiting stops at once when cancelled, even where a blocking call ignores the interrupt. A failure is only thrown here: a failed task would cancel the scope too. */
suspend fun <T> CoroutineScope.request(call: () -> T): T {
    val task = async(Dispatchers.IO) { runCatching { runInterruptible(block = call) } }
    try {
        return task.await().getOrThrow()
    } finally {
        task.cancel()
    }
}
