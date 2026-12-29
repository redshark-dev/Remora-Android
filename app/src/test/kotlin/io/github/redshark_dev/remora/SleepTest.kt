package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class SleepTest {
    @Test
    fun `the scale reaches every stop`() {
        for (step in SLEEPS) assertEquals(step, sleepAt(pullToSleep(step)))
        for ((pulled, step) in listOf(-9f to -1, -1.6f to -1, -1.4f to 0, 0.4f to 0, 0.6f to 1, 30f to 24)) assertEquals(step, sleepAt(pulled), "$pulled")
    }

    @Test
    fun `a minute that has begun counts`() {
        for ((left, shown) in listOf(-5L to 0, 0L to 0, 1L to 1, 60_000L to 1, 60_001L to 2, 1_800_000L to 30)) assertEquals(shown, minutes(left), "$left")
    }

    @Test
    fun `the sound fades out in the last 10 s`() {
        for ((left, loud) in listOf(60_000L to 1f, 10_000L to 1f, 5_000L to 0.5f, 0L to 0f, -50L to 0f)) assertEquals(loud, loudness(left), "$left")
    }
}
