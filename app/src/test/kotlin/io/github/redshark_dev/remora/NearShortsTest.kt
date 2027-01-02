package io.github.redshark_dev.remora

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class NearShortsTest {
    private class Loading(override val source: String) : Beginning<String>() {
        var released = 0
        override fun release() {
            released++
        }
    }

    private val asked = mutableListOf<String>()
    private val begun = mutableListOf<Loading>()
    private val waiting = mutableListOf<String>()
    private val held get() = begun.filter { it.released == 0 }.map { it.source }
    private var spare = Spare.Enough
    private var time = 0L
    private var ask: suspend (String) -> Pair<String, String> = { "video $it" to it }

    private fun TestScope.near() = NearShorts(
        CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()), { time }, { spare }, { asked += it; ask(it) }, { it in waiting }, { id, _ -> waiting += id },
    ) { source: String -> Loading(source).also(begun::add) }

    /** As the player does it. */
    private fun TestScope.look(near: NearShorts<String, String>, vararg ids: String) = launch { near.load(ids.toList()) }.also { testScheduler.runCurrent() }

    private fun TestScope.wait(ms: Long = 1_000) {
        testScheduler.advanceTimeBy(ms)
        testScheduler.runCurrent()
    }

    private fun TestScope.loaded() {
        begun.last().loaded.complete(true)
        testScheduler.runCurrent()
    }

    /** Opens one and leaves it as a swipe does. */
    private suspend fun TestScope.swipe(near: NearShorts<String, String>, to: String, vararg ids: String) {
        near.release(remember = true)
        near.take(to)
        look?.cancelAndJoin()
        look = look(near, *ids)
    }

    private var look: Job? = null

    @Test
    fun `1 loads after the other, addresses before data`() = runTest {
        spare = Spare.Nothing
        val look = look(near(), "b", "c", "d")
        wait()
        assertEquals(emptyList(), asked)
        spare = Spare.Addresses
        wait()
        assertEquals(listOf("b", "c", "d"), asked)
        assertEquals(emptyList(), held)
        spare = Spare.Enough
        wait()
        assertEquals(listOf("b"), held)
        loaded()
        assertEquals(listOf("b", "c"), held)
        loaded()
        loaded()
        assertEquals(listOf("b", "c", "d"), held)
        assertEquals(true, look.isCompleted)
    }

    @Test
    fun `the next one waits in a player once it has loaded, the one before if it is remembered`() = runTest {
        val near = near()
        swipe(near, "a", "b", "c")
        assertEquals(emptyList(), waiting)
        spare = Spare.Nothing
        loaded()
        assertEquals(emptyList(), waiting)
        spare = Spare.Enough
        wait()
        assertEquals(listOf("b"), waiting)
        loaded()
        assertEquals(listOf("b"), waiting)
        waiting.clear()
        near.release(remember = true)
        near.take("d")
        look(near, "0").cancelAndJoin()
        launch { near.load(listOf("e"), before = "a") }
        wait()
        assertEquals(listOf("a"), waiting)
        loaded()
        assertEquals(listOf("a", "e"), waiting)
        launch { near.load(emptyList(), before = "unknown") }
        wait()
        assertEquals(listOf("a", "e"), waiting)
    }

    @Test
    fun `what waits in a player loads no second time`() = runTest {
        waiting += "b"
        look(near(), "b", "c")
        assertEquals(listOf("c"), held)
        loaded()
        assertEquals(listOf("b"), waiting)
    }

    @Test
    fun `what still loads stops while the open one starves and goes on afterwards`() = runTest {
        look(near(), "b", "c")
        loaded()
        spare = Spare.Nothing
        wait()
        assertEquals(listOf("b"), held)
        spare = Spare.Enough
        wait()
        assertEquals(listOf("b", "c"), held)
        assertEquals(listOf("b", "c"), asked)
        loaded()
    }

    @Test
    fun `what a swipe makes useless stops, and the next one comes first`() = runTest {
        val answer = CompletableDeferred<Nothing>()
        ask = { if (it == "c") answer.await() else "video $it" to it }
        val near = near()
        swipe(near, "a", "b", "c")
        loaded()
        near.release(remember = true)
        near.take("b")
        near.release(remember = true)
        near.take("d")
        look?.cancelAndJoin()
        look = look(near, "e", "f")
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), asked)
        assertEquals(listOf("e"), held)
        swipe(near, "b", "d", "e")
        assertEquals(listOf("d"), held)
        loaded()
        assertEquals(listOf("d", "e"), held)
        loaded()
    }

    @Test
    fun `the one that opens is asked for at once`() = runTest {
        val near = near()
        launch(start = CoroutineStart.UNDISPATCHED) { near.take("a") }
        assertEquals(listOf("a"), asked)
    }

    @Test
    fun `the last 10 played are not asked for again, and only their answers stay`() = runTest {
        val near = near()
        val ids = List(12) { "$it" }
        for (id in ids) swipe(near, id)
        assertEquals(ids, asked)
        near.release(remember = true)
        assertEquals("video 1" to "1", near.take("1"))
        assertEquals(ids, asked)
        assertEquals(emptyList(), held)
        near.release(remember = true)
        look(near)
        near.take("11")
        near.release(remember = false)
        near.take("0")
        near.release(remember = true)
        near.take("11")
        assertEquals(ids + "0" + "11", asked)
    }

    @Test
    fun `closing releases all that has loaded`() = runTest {
        val near = near()
        swipe(near, "a", "b", "c")
        loaded()
        loaded()
        near.take("b")
        near.release(remember = true)
        look(near)
        assertEquals(List(2) { 1 }, begun.map { it.released })
    }

    @Test
    fun `one that fails holds up none and is asked for anew`() = runTest {
        ask = { if (it == "b") throw IOException() else it to it }
        val near = near()
        look(near, "b", "c", "d")
        assertEquals(listOf("c"), held)
        begun.last().loaded.complete(false)
        wait()
        assertEquals(listOf("d"), held)
        assertFailsWith<IOException> { near.take("b") }
        near.take("c")
        assertEquals(listOf("b", "c", "d", "b", "c"), asked)
        loaded()
    }

    @Test
    fun `one that hangs can be left and is not remembered`() = runTest {
        val answer = CompletableDeferred<Nothing>()
        var cancelled = 0
        ask = { try { answer.await() } finally { cancelled++ } }
        val near = near()
        val look = look(near, "b", "c")
        val taking = launch { near.take("b") }
        wait()
        taking.cancelAndJoin()
        near.release(remember = true)
        wait()
        assertEquals(1, cancelled)
        assertEquals(listOf("b", "c"), asked)
        look.cancelAndJoin()
        look(near)
        wait()
        assertEquals(2, cancelled)
    }

    @Test
    fun `what fails in the player or has grown old is asked for anew`() = runTest {
        val near = near()
        look(near, "b", "c")
        loaded()
        loaded()
        near.take("b")
        near.take("b")
        assertEquals(listOf("b", "c", "b"), asked)
        time = HOUR + 1
        near.take("c")
        near.take("b")
        assertEquals(listOf("b", "c", "b", "c", "b"), asked)
        assertEquals(emptyList(), held)
    }

    @Test
    fun `an error while it is open comes through`() = runTest {
        val answer = CompletableDeferred<Pair<String, String>>()
        ask = { answer.await() }
        val near = near()
        look(near, "b")
        launch { answer.completeExceptionally(IOException()) }
        assertFailsWith<IOException> { near.take("b") }
    }
}
