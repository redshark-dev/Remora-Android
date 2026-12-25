package io.github.redshark_dev.remora

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import androidx.compose.ui.unit.Velocity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class SheetTest {
    private val sheet = Sheet(TestScope(), opened = true).apply { extent = 128 }

    /** What the sheet takes of a drag before and after its list. */
    private fun drag(by: Float) = Offset(0f, by).let { sheet.onPreScroll(it, UserInput).y to sheet.onPostScroll(Offset.Zero, it, UserInput).y }

    @Test
    fun `the list scrolls while the sheet rests, and the sheet moves while it is between 2 places`() {
        sheet.above = 48
        assertEquals(0f to -32f, drag(-32f))
        assertEquals(-16f to 0f, drag(-32f))
        assertEquals(0f to 0f, drag(-32f))
        assertEquals(-0.375f, sheet.hidden)
        assertEquals(0f to 32f, drag(32f))
        assertEquals(32f, sheet.onPreScroll(Offset(0f, 32f), UserInput).y)
    }

    @Test
    fun `a sheet without room above it only goes down`() {
        assertEquals(0f to 0f, drag(-32f))
        assertEquals(0f to 32f, drag(32f))
        assertEquals(0.25f, sheet.hidden)
    }

    @Test
    fun `a swipe that scrolled the list stops at its start, only the next one moves the sheet`() = runTest {
        sheet.onPostScroll(Offset(0f, 8f), Offset(0f, 32f), UserInput)
        assertEquals(0f to 0f, drag(32f))
        sheet.onPreFling(Velocity.Zero)
        assertEquals(0f to 32f, drag(32f))
    }

    @Test
    fun `a sheet is there from the tap that opens it until it has slid out`() {
        val closed = Sheet(TestScope())
        assertFalse(closed.visible)
        closed.show()
        assertTrue(closed.visible)
        sheet.drag(128f)
        sheet.close()
        assertFalse(sheet.visible)
    }
}
