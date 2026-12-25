package io.github.redshark_dev.remora

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class FoldTest {
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private val channel = OpenChannel(youtube { """{"contents":[{"tabRenderer":{"title":"Videos"}},{"tabRenderer":{"title":"Shorts"}}]}""" }, Taps(), scope, "id", "Name", null)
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
}
