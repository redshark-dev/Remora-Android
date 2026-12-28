package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryTest {
    @Test
    fun `a video is watched within its last part`() {
        // Length and start of the last part, in seconds.
        for ((length, from) in listOf(20L to 18L, 300L to 270L, 900L to 810L, 18_000L to 17_910L)) {
            assertEquals(false, watched(from * 1000 - 1, length), "$length s")
            assertEquals(true, watched(from * 1000, length), "$length s")
            assertEquals(true, watched(length * 1000, length), "$length s")
        }
        assertEquals(false, watched(60_000, 0), "unknown length")
    }

    @Test
    fun `goes on where it was left`() {
        val left = Left(60_000, false)
        val cases = listOf(
            Triple(true, false, Start(60_000)),
            Triple(false, false, Start(0)),
            Triple(true, true, Start(60_000, 0)),
            Triple(false, true, Start(0, 60_000)),
        )
        for ((goOn, offer, start) in cases) {
            assertEquals(start, start(left, goOn, offer))
            assertEquals(Start(0), start(null, goOn, offer), "never opened")
            assertEquals(Start(0), start(Left(9_999, false), goOn, offer), "left in the first 10 s")
            assertEquals(Start(0), start(Left(60_000, true), goOn, offer), "watched")
        }
        assertEquals(Start(10_000, 0), start(Left(10_000, false), true, true))
    }
}
