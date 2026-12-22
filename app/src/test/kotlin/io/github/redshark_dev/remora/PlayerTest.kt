package io.github.redshark_dev.remora

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerTest {
    @Test
    fun `the picture fills one side of the window and is centred on the other`() {
        assertEquals(Rect(200f, 0f, 1800f, 900f), fit(Size(2000f, 900f), 16f / 9))
        assertEquals(Rect(0f, 500f, 900f, 1500f), fit(Size(900f, 2000f), 0.9f))
    }

    @Test
    fun `a pull flips past the middle or with a flick, unless it is thrown back`() {
        val cases = listOf(
            Triple(0.4f, 0f, false),
            Triple(0.6f, 0f, true),
            Triple(0.1f, 900f, true),
            Triple(0.9f, -900f, false),
        )
        for ((pull, velocity, flipped) in cases) assertEquals(flipped, flips(pull, velocity), "$pull at $velocity")
    }

    @Test
    fun `a jump stays inside the video, also while its length is unknown`() {
        assertEquals(0, skipTo(4_000, 60_000, -10))
        assertEquals(60_000, skipTo(55_000, 60_000, 10))
        assertEquals(15_000, skipTo(5_000, Long.MIN_VALUE + 1, 10))
    }

    @Test
    fun `times name hours only when there are any`() {
        assertEquals("0:02", clock(2_900))
        assertEquals("10:35", clock(635_000))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
