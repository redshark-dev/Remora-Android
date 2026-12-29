package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeedTest {
    @Test
    fun `a stored speed lies on a step or counts as the default`() {
        val cases = listOf(null to 1f, "" to 1f, "fast" to 1f, "NaN" to 1f, "0" to 1f, "3.05" to 1f, "0.25" to 0.25f, "3.0" to 3f, "1.27" to 1.25f, "1.05" to 1.05f)
        for ((stored, speed) in cases) assertEquals(speed, speedOf(stored), "$stored")
    }

    @Test
    fun `the scale stays at 1× for a while and reaches every step`() {
        for (pulled in listOf(-1.5f, -0.5f, 0f, 1.5f)) assertEquals(1f, scaleAt(pulled), "$pulled")
        for (speed in (5..60).map { it / 20f }) assertEquals(speed, snapped(scaleAt(pullTo(speed))))
    }

    @Test
    fun `a speed names no needless digits`() {
        for ((speed, name) in listOf(1f to "1×", 0.5f to "0.5×", 1.05f to "1.05×", 3f to "3×")) assertEquals(name, speedName(speed))
    }

    @Test
    fun `a faster video is over sooner`() {
        assertEquals("8:47", clock(timeLeft(424_000, 1_083_000, 1.25f)))
        assertEquals(0, timeLeft(61_000, 60_000, 0.5f))
    }
}
