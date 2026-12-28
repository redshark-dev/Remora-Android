package io.github.redshark_dev.remora

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class FoldTest {
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private val channel = OpenChannel(youtube { """{"contents":[{"tabRenderer":{"title":"Videos"}},{"tabRenderer":{"title":"Shorts"}}]}""" }, Taps(), shorts().first, scope, "id", "Name", null)
        .also { runBlocking { scope.coroutineContext.job.children.toList().joinAll() } }

    private fun fold(sheet: Sheet, info: Sheet = Sheet(TestScope())) = Fold(channel, sheet, Sheet(TestScope()), info, ScrollState(0)).apply {
        banner = 100f
        line = 40f
    }

    private fun Fold.drag(by: Float) = Offset(0f, by).let { if (by < 0) onPreScroll(it, UserInput) else onPostScroll(Offset.Zero, it, UserInput) }.y

    @Test
    fun `every list keeps what it folded away`() {
        val fold = fold(Sheet(TestScope(), opened = true, whole = true))
        assertEquals(listOf(-120f, 20f), listOf(fold.drag(-120f), fold.lineShown))
        assertEquals(listOf(-20f, 0f), listOf(fold.drag(-50f), fold.lineShown))
        channel.pager.requestScrollToPage(1)
        assertEquals(listOf(0f, 40f), listOf(fold.folded, fold.lineShown))
        channel.pager.requestScrollToPage(0, 0.25f)
        assertEquals(105f, fold.folded)
        channel.pager.requestScrollToPage(0)
        assertEquals(140f, fold.folded)
        assertEquals(30f, fold.drag(30f))
        assertEquals(110f, fold.folded)
    }

    @Test
    fun `a chosen page folds and unfolds without the pages in between`() = runBlocking {
        val fold = fold(Sheet(TestScope(), opened = true, whole = true))
        fold.drag(-140f)
        val clock = BroadcastFrameClock()
        val seen = mutableListOf(fold.folded)
        val slid = Job()
        val turning = launch(clock + Dispatchers.Unconfined) {
            fold.turn(1) {
                channel.pager.requestScrollToPage(1)
                seen += fold.folded
                slid.join()
            }
        }
        for (frame in 0..120) {
            clock.sendFrame(frame * 16_000_000L)
            seen += fold.folded
        }
        slid.complete()
        turning.join()
        assertEquals(listOf(140f, 140f, 0f), listOf(seen[0], seen[1], fold.folded))
        assertTrue(seen.zipWithNext().all { (a, b) -> a - b < 40 }, "$seen")
    }

    @Test
    fun `an inner page starts with what the list has folded away and gives it back`() {
        val sheet = Sheet(TestScope(), opened = true, whole = true)
        fold(sheet).drag(-140f)
        val info = Sheet(TestScope(), opened = true).apply { extent = 100 }
        val fold = fold(sheet, info)
        assertEquals(140f, fold.folded)
        fold.drag(140f)
        assertEquals(0f, fold.folded)
        info.drag(50f)
        assertEquals(70f, fold.folded)
    }

    @Test
    fun `a sheet has no banner to fold, and a scrolled one stays without it when pulled up`() {
        val sheet = Sheet(TestScope(), opened = true).apply {
            extent = 100
            above = 50
        }
        val fold = fold(sheet)
        assertEquals(-40f, fold.drag(-60f))
        sheet.drag(-50f)
        assertEquals(140f, fold.folded)
    }

    @Test
    fun `a sheet on its way takes the whole drag, so nothing folds`() {
        val sheet = Sheet(TestScope(), opened = true).apply { extent = 1691 }
        val fold = fold(sheet)
        sheet.drag(300f)
        repeat(20) {
            val drag = Offset(0f, -7.3f)
            fold.onPreScroll(drag - sheet.onPreScroll(drag, UserInput), UserInput)
        }
        assertEquals(40f, fold.lineShown)
    }
}
