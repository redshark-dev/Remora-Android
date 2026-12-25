package io.github.redshark_dev.remora

import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SwipeTest {
    @Test
    fun `rests open or closed`() {
        class Case(val from: Float, val offset: Float, val velocity: Float, val rest: Float, val left: Float = 100f, val right: Float = 100f)
        val cases = listOf(
            Case(0f, -30f, 0f, 0f),
            Case(0f, -50f, 0f, -100f),
            Case(0f, 50f, 0f, 100f),
            // Thrown open, and thrown back.
            Case(0f, -20f, -1_000f, -100f),
            Case(0f, -50f, 1_000f, 0f),
            // No buttons on that side.
            Case(0f, 50f, 1_000f, 0f, right = 0f),
            Case(0f, -50f, -1_000f, 0f, left = 0f),
            // Pushed back a little, and far enough.
            Case(-100f, -90f, 0f, -100f),
            Case(-100f, -40f, 0f, 0f),
            Case(100f, 90f, 0f, 100f),
            Case(100f, 40f, 0f, 0f),
        )
        for (case in cases) with(case) { assertEquals(rest, restOf(from, offset, velocity, left, right), 0f, "$from $offset $velocity") }
    }

    @Test
    fun `the ring is full past the buttons and within the picture`() {
        val density = Density(2f)
        for (width in listOf(208, 312, 656, 2_000)) for (buttons in 1..2) {
            val full = density.fullAt(buttons, width)
            assertTrue(full > buttons * density.slot(width) && full < width, "$buttons on $width")
        }
    }
}
