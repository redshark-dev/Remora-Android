package io.github.redshark_dev.remora

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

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
    fun `settles without passing its place or leaving it again`() {
        class Case(val from: Float, val at: Float, val velocity: Float)
        val cases = listOf(Case(-380f, -300f, 0f), Case(-380f, -300f, 6_000f), Case(-380f, -300f, -6_000f), Case(-50f, 0f, 3_000f), Case(-200f, -300f, -3_000f))
        for (case in cases) with(case) {
            val places = mutableListOf(from)
            runBlocking(Frames()) { settle(from, at, velocity) { places += it } }
            val left = places.map { kotlin.math.abs(at - it) }
            assertEquals(left.sortedDescending(), left, "$from $at $velocity")
            assertTrue(places.none { (at - it) * (at - from) < 0 }, "$from $at $velocity")
            assertEquals(at, places.last())
        }
    }

    private class Frames : MonotonicFrameClock {
        var now = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            now += 8_333_333
            return onFrame(now)
        }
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
