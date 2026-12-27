package io.github.redshark_dev.remora

import androidx.compose.runtime.mutableStateListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SelectionTest {
    private val shown = mutableStateListOf("a", "b", "c")
    private val selection = Selection<String>({ it }, { 1 }) { shown }

    @Test
    fun `keeps the order on the screen and ends with the last one`() {
        selection.tap("c")
        selection.tap("a")
        assertEquals(listOf("a", "c"), selection.chosen)
        selection.tap("a")
        selection.tap("c")
        assertFalse(selection.active)
    }

    @Test
    fun `all takes in what loads later, except what was taken away`() {
        selection.all()
        selection.tap("b")
        shown += "d"
        assertEquals(listOf("a", "c", "d"), selection.chosen)
        assertFalse(selection.complete)
        selection.tap("b")
        assertTrue(selection.complete)
        selection.tap("b")
        listOf("a", "c", "d").forEach(selection::tap)
        assertFalse(selection.active)
    }

    @Test
    fun `starts anew after the chosen ones have left the screen`() {
        selection.tap("a")
        shown.remove("a")
        assertFalse(selection.active)
        selection.tap("b")
        shown += "a"
        assertEquals(listOf("b"), selection.chosen)
    }
}
