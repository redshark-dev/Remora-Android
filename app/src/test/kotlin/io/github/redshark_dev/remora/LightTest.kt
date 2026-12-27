package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class LightTest {
    @Test
    fun `each row comes after the one above, from the 7th on all together`() {
        val starts = (0..20).map { row -> (0..2_000).last { entered(it.toFloat(), row) == 0f } }
        assertEquals(listOf(0, 55, 110, 165, 220, 275) + List(15) { 330 }, starts)
        assertEquals(listOf(0f, 1f, 1f), listOf(0f, 260f, 2_000f).map { entered(it, 0) })
    }
}
