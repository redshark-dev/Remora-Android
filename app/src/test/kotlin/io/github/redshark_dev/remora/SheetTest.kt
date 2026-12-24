package io.github.redshark_dev.remora

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.TestScope

class SheetTest {
    private val sheet = Sheet(TestScope(), open = true).apply { extent = 128 }

    /** What the sheet takes of a drag before and after its list. */
    private fun drag(by: Float) = Offset(0f, by).let { sheet.onPreScroll(it, UserInput).y to sheet.onPostScroll(Offset.Zero, it, UserInput).y }

    @Test
    fun `the list scrolls while the sheet rests, and the sheet moves while it is between 2 places`() {
        sheet.above = 48
        assertEquals(0f to -32f, drag(-32f))
        assertEquals(-32f to -16f, drag(-32f))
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
}
