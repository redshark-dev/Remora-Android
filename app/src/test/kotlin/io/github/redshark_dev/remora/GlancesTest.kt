package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class GlancesTest {
    @Test
    fun `half of a picture has to be in view, and the nearest to the middle comes first`() {
        val pictures = listOf(Placed("above", -60, 100), Placed("half above", -50, 100), Placed("middle", 400, 100), Placed("half below", 950, 100), Placed("below", 960, 100))
        assertEquals(listOf("middle", "half above", "half below"), pictures.inView(1_000))
    }

    @Test
    fun `a picture is shown once it was in view for 1 s on end`() {
        val glance = Glance()
        assertEquals(emptySet(), glance.look(listOf("a", "b"), 0))
        assertEquals(emptySet(), glance.look(listOf("a"), 800))
        assertEquals(setOf("a"), glance.look(listOf("a", "b"), 1_000))
        assertEquals(setOf("a"), glance.look(listOf("a", "b"), 1_800))
        assertEquals(setOf("a", "b"), glance.look(listOf("a", "b"), 2_000))
    }

    @Test
    fun `whoever rests for 4 to 20 s and scrolls on lingered`() {
        for ((rest, lingered) in listOf(3_999L to null, 4_000L to "a", 20_000L to "a", 20_001L to null)) {
            val glance = Glance()
            glance.rest(100)
            glance.look(listOf("a", "b"), 100)
            assertEquals(lingered, glance.scroll(100 + rest), "$rest")
        }
    }
}
