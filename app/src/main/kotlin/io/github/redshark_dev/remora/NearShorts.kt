package io.github.redshark_dev.remora

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The first seconds of a [source], which load from the moment it exists. */
abstract class Beginning<S> {
    abstract val source: S

    /** Whether they have loaded, once that is certain. */
    val loaded = CompletableDeferred<Boolean>()

    abstract fun release()
}

/** What the open Short leaves of the line to the next ones. */
enum class Spare { Nothing, Addresses, Enough }

/** Loads the beginnings of the next Shorts, 1 at a time, and remembers the answers of the last ones played. Of those beside the open one, a player [waits] with what it gets by [ready]. */
class NearShorts<V, S>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val spare: () -> Spare,
    private val ask: suspend (String) -> Pair<V, S>,
    private val waits: (String) -> Boolean,
    private val ready: (String, S) -> Unit,
    private val beginning: (S) -> Beginning<S>,
) {
    private class Near<V, S>(val since: Long, val answer: Deferred<Pair<V, S>>, var beginning: Beginning<S>? = null)

    private val near = mutableMapOf<String, Near<V, S>>()
    private val played = ArrayDeque<String>()
    private var taken: String? = null

    private fun Near<V, S>.useless() = answer.isCancelled || now() - since !in 0..HOUR

    private fun near(id: String) = near.getOrPut(id) { Near(now(), scope.async(start = CoroutineStart.UNDISPATCHED) { ask(id) }) }

    /** What still loads for others than these [ids] stops. The first one comes first. The one [before] gets ready if it is remembered. */
    suspend fun load(ids: List<String>, before: String? = null) = coroutineScope {
        for ((id, one) in near.toMap()) when {
            id == taken -> Unit
            one.useless() || id !in ids && id !in played -> drop(id)
            id !in ids -> stop(one)
        }
        val answered = Channel<String>(Channel.UNLIMITED)
        launch {
            for (id in ids) {
                while (id !in near && spare() == Spare.Nothing) delay(LOOK_MS)
                val one = near(id)
                one.answer.join()
                if (!one.answer.isCancelled) answered.send(id) else if (near[id] === one && id != taken) drop(id)
            }
            answered.close()
        }
        near[before]?.takeIf { it.answer.isCompleted && !it.answer.isCancelled }?.let { hand(before!!, it) }
        for (id in answered) {
            begin(id)
            if (id == ids.first()) near[id]?.let { hand(id, it) }
        }
    }

    private suspend fun begin(id: String) {
        while (id != taken && !waits(id)) {
            val one = near[id] ?: return
            when (spare()) {
                Spare.Nothing -> stopLoading()
                Spare.Addresses -> Unit
                Spare.Enough -> if (one.beginning == null) {
                    stopLoading()
                    one.beginning = beginning(one.answer.await().second)
                }
            }
            val loaded = withTimeoutOrNull(LOOK_MS) { one.beginning?.loaded?.await() ?: awaitCancellation() } ?: continue
            if (!loaded) drop(id)
            return
        }
    }

    private suspend fun hand(id: String, one: Near<V, S>) {
        while (spare() == Spare.Nothing) delay(LOOK_MS)
        if (id != taken && !waits(id)) ready(id, one.beginning?.source ?: one.answer.await().second)
    }

    /** What was asked for too early, failed or is taken again is asked for anew, so its error shows. */
    suspend fun take(id: String): Pair<V, S> {
        release(remember = false)
        if (near[id]?.useless() == true) drop(id)
        taken = id
        val one = near(id)
        val (video, source) = one.answer.await()
        return video to (one.beginning?.source ?: source)
    }

    /** The player still holds what it took until it stops. */
    fun release(remember: Boolean) {
        val id = taken ?: return
        taken = null
        val one = near[id] ?: return
        if (!remember || !one.answer.isCompleted || one.answer.isCancelled) return drop(id)
        stop(one)
        played.remove(id)
        played.addLast(id)
        if (played.size > PLAYED) played.removeFirst()
    }

    private fun stopLoading() = near.filter { (id, it) -> id != taken && it.beginning?.loaded?.isCompleted == false }.values.forEach(::stop)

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
        const val PLAYED = 10
    }
}
