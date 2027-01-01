package io.github.redshark_dev.remora

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val held get() = begun.filter { it.released == 0 }.map { it.source }
    private var spare = Spare.Enough
    private var time = 0L
    private var ask: suspend (String) -> Pair<String, String> = { "video $it" to it }

    private fun TestScope.near() = NearShorts(
        CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()), { time }, { spare }, { asked += it; ask(it) },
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

    @Test
    fun `1 loads after the other, and only once the open one has enough`() = runTest {
        spare = Spare.NothingNew
        val look = look(near(), "b", "a", "c")
        wait()
        assertEquals(listOf("b"), asked)
        assertEquals(emptyList(), held)
        spare = Spare.Enough
        wait()
        assertEquals(listOf("b"), held)
        loaded()
        assertEquals(listOf("b", "a"), held)
        loaded()
        loaded()
        assertEquals(listOf("b", "a", "c"), asked)
        assertEquals(true, look.isCompleted)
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
    fun `swiping on and back asks for none twice and holds only those beside the open one`() = runTest {
        val near = near()
        var look = look(near, "b", "c")
        loaded()
        loaded()
        assertEquals("video b" to "b", near.take("b"))
        look.cancelAndJoin()
        look = look(near, "c", "a", "d")
        loaded()
        loaded()
        assertEquals(listOf("b", "c", "a", "d"), held)
        assertEquals("video a" to "a", near.take("a"))
        look.cancelAndJoin()
        look(near, "b", "c")
        loaded()
        assertEquals(setOf("a", "b", "c"), held.toSet())
        assertEquals(listOf("b", "c", "a", "d"), asked)
        near.release()
        look(near)
        assertEquals(emptyList(), held)
        assertEquals(List(begun.size) { 1 }, begun.map { it.released })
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
        assertNull(near.take("b"))
        assertNull(near.take("c"))
        loaded()
    }

    @Test
    fun `one that hangs can be left, and closing drops it`() = runTest {
        val answer = CompletableDeferred<Nothing>()
        var cancelled = false
        ask = { try { answer.await() } finally { cancelled = true } }
        val near = near()
        val look = look(near, "b")
        val taking = launch { near.take("b") }
        wait()
        taking.cancelAndJoin()
        look.cancelAndJoin()
        near.release()
        look(near)
        assertEquals(true, cancelled)
    }

    @Test
    fun `what fails in the player or has grown old is asked for anew`() = runTest {
        val near = near()
        look(near, "b", "c")
        loaded()
        loaded()
        near.take("b")
        assertNull(near.take("b"))
        time = HOUR + 1
        assertNull(near.take("c"))
        assertEquals(emptyList(), held)
    }

    @Test
    fun `an error while it is open comes through`() = runTest {
        ask = { throw IOException() }
        val near = near()
        launch { near.load(listOf("b")) }
        testScheduler.runCurrent()
        assertNull(near.take("b"))
        val answer = CompletableDeferred<Pair<String, String>>()
        ask = { answer.await() }
        look(near, "c")
        launch { answer.completeExceptionally(IOException()) }
        assertFailsWith<IOException> { near.take("c") }
    }
}
