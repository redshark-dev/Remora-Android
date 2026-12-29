package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield

@OptIn(ExperimentalCoroutinesApi::class)
class HomeTest {
    private val table = Table()
    private var hidden = emptySet<String>()
    private var first = false
    private val settings = LiveSettings { NoSettings }
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    private var answer: suspend (shown: Set<String>) -> List<String> = { error("") }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an old feed is renewed at the opening, and any if so set`() {
        answer = { listOf("new") }
        val cases = listOf(HOUR / 2 to "old", 2 * HOUR to "new", -HOUR to "new")
        for ((age, video) in cases) assertEquals(video, opened(age).run { swap(); shown() }, "$age ms old")
        settings[renewal] = Renewal.Always
        assertEquals("new", opened(0).run { swap(); shown() })
    }

    @Test
    fun `a renewed feed waits until it may take its place`() {
        answer = { if (it.isEmpty()) listOf("new") else listOf("more") }
        val home = opened(2 * HOUR)
        assertEquals(listOf("old", "new"), listOf(home.shown(), table.shown()))
        // The feed that still shows goes on, and leaves the stored one alone.
        home.more()
        assertEquals(listOf("old more", "new"), listOf(home.shown(), table.shown()))
        home.swap()
        home.more()
        assertEquals(listOf("new more", "new more"), listOf(home.shown(), table.shown()))
        assertEquals(listOf(0, 1), table.rows.map { it.place })
    }

    @Test
    fun `a hidden video keeps its place and is not suggested again`() {
        val asked = mutableListOf<Set<String>>()
        answer = {
            asked += it
            listOf("more")
        }
        hidden = setOf("old")
        val home = opened(0)
        assertEquals("" to "old", home.shown() to table.shown())
        home.more()
        assertEquals("more" to "old more", home.shown() to table.shown())
        assertEquals(listOf(0, 1), table.rows.map { it.place })
        assertEquals(listOf(setOf("old")), asked)
    }

    @Test
    fun `more videos that come after a renewal are not stored with it`() {
        val gate = CompletableDeferred<Unit>()
        val asked = CompletableDeferred<Unit>()
        answer = {
            if (it.isEmpty()) listOf("new") else {
                asked.complete(Unit)
                gate.await()
                listOf("late")
            }
        }
        val home = opened(1)
        home.feed.more(home.feed.rest as Feed.Rest.More)
        runBlocking { asked.await() }
        home.renew()
        runBlocking { while (home.fresh == null) yield() }
        gate.complete(Unit)
        finish()
        assertEquals(listOf("old late", "new"), listOf(home.shown(), table.shown()))
    }

    @Test
    fun `without a connection the stored feed stays`() {
        answer = { throw IOException() }
        val home = opened(2 * HOUR)
        assertEquals(listOf("old", "old"), listOf(home.shown(), table.shown()))
        assertEquals(listOf(true, true, null), listOf(home.failed, home.untold, home.loading))
        answer = { listOf("new") }
        home.renew()
        finish()
        home.swap()
        assertEquals("new" to false, home.shown() to home.failed)
    }

    @Test
    fun `the first suggestions come once something is learned`() {
        val watched = CompletableDeferred<Unit>()
        var asked = 0
        answer = {
            asked++
            listOf("first")
        }
        val home = home(Learned(flow {
            emit(false)
            watched.await()
            emit(true)
        }))
        home.load()
        runBlocking { while (!home.known) yield() }
        assertEquals("" to 0, home.shown() to asked)
        watched.complete(Unit)
        finish()
        assertEquals("first" to 1, home.shown() to asked)
    }

    @Test
    fun `only the very first start asks, until something is learned or said`() {
        val watched = CompletableDeferred<Unit>()
        fun started() = home(Learned(flow {
            emit(false)
            watched.await()
            emit(true)
        })).apply {
            load()
            runBlocking { while (!known) yield() }
        }
        assertEquals(false, started().asking)
        first = true
        answer = { listOf("first") }
        val told = started()
        val other = started()
        assertEquals(true to true, told.asking to other.asking)
        told.like(listOf("hiking"))
        runBlocking { while (told.asking || told.loading != null) yield() }
        assertEquals("first", told.shown())
        watched.complete(Unit)
        finish()
        assertEquals(false to "first", other.asking to other.shown())
    }

    @Test
    fun `without a connection the question ends too, and the words stay`() {
        first = true
        answer = { throw IOException() }
        val learned = Learned(flowOf(false))
        val home = home(learned)
        home.load()
        finish()
        home.like(listOf("hiking"))
        finish()
        assertEquals(Triple(false, true, listOf("hiking")), Triple(home.asking, home.failed, learned.words().map { it.text }))
    }

    @Test
    fun `forgetting can be undone until it is carried out, then the feed goes too`() {
        answer = { emptyList() }
        val learned = Learned().apply { put(Preference("a", "A", 1.0, 0.0, 0)) }
        val home = opened(0, learned)
        home.forget()
        finish()
        assertEquals(1 to "old", learned.all().size to home.shown())
        home.forgetting = true
        home.forget()
        finish()
        home.swap()
        assertEquals(Triple(0, "", ""), Triple(learned.all().size, home.shown(), table.shown()))
    }

    private fun home(learned: Learned) = Home(settings, { table }, { learned }, { first }, { it.id in hidden }, scope) { shown -> answer(shown).map(::video) }

    private fun opened(age: Long, learned: Learned = Learned(flowOf(true))): Home {
        table.rows = listOf(Suggestion(0, video("old"), System.currentTimeMillis() - age))
        return home(learned).apply {
            load()
            open()
            finish()
        }
    }

    private fun Home.more() {
        feed.more(feed.rest as Feed.Rest.More)
        finish()
    }

    /** What ends may have started something else. */
    private fun finish() = runBlocking {
        while (true) (scope.coroutineContext.job.children.firstOrNull() ?: break).join()
    }

    private fun Home.shown() = feed.items.joinToString(" ") { it.id }

    private fun Table.shown() = rows.joinToString(" ") { it.video.id }

    private fun video(id: String) = SearchResult(id, "", null, null, null, null, null)

    private class Table : StoredFeed {
        @Volatile var rows = emptyList<Suggestion>()
        override fun all() = rows
        override fun since() = rows.firstOrNull()?.since
        override fun add(suggestions: List<Suggestion>) {
            rows += suggestions
        }

        override fun clear() {
            rows = emptyList()
        }
    }
}
