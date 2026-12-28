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

/** A list that loads page by page. */
class Feed<T : Entry>(private val scope: CoroutineScope, @param:StringRes private val failure: Int, private val next: (token: String) -> Batch<T>, private val hides: (T) -> Boolean = { false }) {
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
        load(first)
    }

    fun show(shown: List<T>, next: String?) {
        loading?.cancel()
        all = shown.distinctBy { it.id }
        rest = next?.let { Rest.More(it) } ?: Rest.End
    }

    fun clear() {
        loading?.cancel()
        all = emptyList()
        rest = null
    }

    fun more(more: Rest.More) = load { next(more.token) }

    private fun load(page: () -> Batch<T>) {
        loading?.cancel()
        rest = Rest.Loading { load(page) }
        loading = scope.launch {
            rest = try {
                val loaded = scope.request(page)
                all = (all + loaded.items).distinctBy { it.id }
                loaded.next?.let { Rest.More(it) } ?: Rest.End
            } catch (_: IOException) {
                Rest.Failed(R.string.no_connection) { load(page) }
            } catch (_: IllegalArgumentException) {
                Rest.Failed(failure) { load(page) }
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
