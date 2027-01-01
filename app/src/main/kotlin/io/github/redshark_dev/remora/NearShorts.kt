package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Unplayable
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeoutOrNull

/** The first seconds of a [source], which load from the moment it exists. */
abstract class Beginning<S> {
    abstract val source: S

    /** Whether they have loaded, once that is certain. */
    val loaded = CompletableDeferred<Boolean>()

    abstract fun release()
}

/** What the open Short leaves of the line to those beside it. */
enum class Spare { Nothing, NothingNew, Enough }

/** Loads the beginnings of the Shorts that swipes lead to, 1 at a time. */
class NearShorts<V, S>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val spare: () -> Spare,
    private val ask: suspend (String) -> Pair<V, S>,
    private val beginning: (S) -> Beginning<S>,
) {
    private class Near<V, S>(val since: Long, val answer: Deferred<Pair<V, S>>, var beginning: Beginning<S>? = null)

    private val near = mutableMapOf<String, Near<V, S>>()
    private var taken: String? = null

    private fun Near<V, S>.old() = now() - since !in 0..HOUR

    /** Those that are no longer among the [ids] go. The first one loads first. */
    suspend fun load(ids: List<String>) {
        near.filter { (id, it) -> id != taken && (id !in ids || it.old()) }.keys.forEach(::drop)
        for (id in ids) try {
            load(id, near.getOrPut(id) { Near(now(), scope.async { ask(id) }) })
        } catch (_: IOException) {
            drop(id)
        } catch (_: Unplayable) {
            drop(id)
        }
    }

    private suspend fun load(id: String, one: Near<V, S>) {
        val (_, source) = one.answer.await()
        while (id != taken) {
            when (spare()) {
                Spare.Nothing -> near.filter { (id, it) -> id != taken && it.beginning?.loaded?.isCompleted == false }.values.forEach(::stop)
                Spare.NothingNew -> Unit
                Spare.Enough -> if (one.beginning == null) one.beginning = beginning(source)
            }
            val loaded = withTimeoutOrNull(LOOK_MS) { one.beginning?.loaded?.await() ?: awaitCancellation() } ?: continue
            if (!loaded) drop(id)
            return
        }
    }

    /** What was asked for too early, failed or is taken again is asked for anew, so its error shows. */
    suspend fun take(id: String): Pair<V, S>? {
        val again = id == taken
        release()
        if (again || near[id]?.old() == true) drop(id)
        val one = near[id] ?: return null
        taken = id
        val (video, source) = one.answer.await()
        return video to (one.beginning?.source ?: source)
    }

    /** The player still holds what it took until it stops. */
    fun release() {
        near[taken]?.let(::stop)
        taken = null
    }

    private fun stop(one: Near<V, S>) {
        one.beginning?.release()
        one.beginning = null
    }

    private fun drop(id: String) {
        val one = near.remove(id) ?: return
        one.answer.cancel()
        stop(one)
    }

    private companion object {
        const val LOOK_MS = 250L
    }
}
