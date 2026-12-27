package io.github.redshark_dev.remora

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.media3.common.PlaybackException
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerTest {
    @Test
    fun `the picture fills one side of the window and is centred on the other`() {
        assertEquals(Rect(200f, 0f, 1800f, 900f), fit(Size(2000f, 900f), 16f / 9))
        assertEquals(Rect(0f, 500f, 900f, 1500f), fit(Size(900f, 2000f), 0.9f))
    }

    @Test
    fun `black bars inside the video leave the window before the picture stops growing`() {
        assertEquals(Rect(0f, -100f, 2000f, 1100f), fit(Size(2000f, 1000f), 2000f / 1200, bars = 0.125f))
        assertEquals(Rect(0f, 0f, 1600f, 900f), fit(Size(1600f, 900f), 16f / 9, bars = 0.125f))
    }

    @Test
    fun `black bars count only what is black on both sides`() {
        fun rows(top: Int, bottom: Int) = List(100) { if (it < top || it >= 100 - bottom) 10 else 90 }
        val cases = listOf(rows(0, 0) to 0, rows(12, 12) to 12, rows(12, 4) to 4, rows(40, 40) to null, rows(100, 0) to null)
        for ((rows, bars) in cases) assertEquals(bars, blackBars(rows))
    }

    @Test
    fun `the cut shrinks at once and grows after 3 equal looks`() {
        val cases = listOf(
            Triple(0, listOf(12, 12), 0),
            Triple(0, listOf(0, 12, 13, 12), 12),
            Triple(0, listOf(12, null, 12, 12), 0),
            Triple(0, listOf(8, 12, 12), 0),
            Triple(12, listOf(12, 12, 0), 0),
            Triple(12, listOf(12, 12, null), 12),
        )
        for ((now, seen, cut) in cases) assertEquals(cut, cut(now, seen), "$now with $seen")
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

    @Test
    fun `a gap between chapters never swallows a short one`() {
        assertEquals(listOf(0f to 98f, 100f to 101f, 102f to 300f), segments(listOf(0f, 100f, 102f), 300f, 2f))
        assertEquals(listOf(0f to 300f), segments(listOf(0f), 300f, 2f))
    }

    @Test
    fun `what was loaded stays known after seeking back`() {
        val before = listOf(100L..150L)
        assertEquals(listOf(100L..150L, 20L..30L), before.with(20L..30L))
        assertEquals(listOf(100L..160L), before.with(120L..160L))
        assertEquals(listOf(20L..150L), before.with(20L..30L).with(30L..100L))
    }

    @Test
    fun `the video shrinks with the list and stays small once its start is gone`() {
        assertEquals(listOf(0f, 0.5f, 1f, 1f), listOf(0, -100, -200, -900).map { shrunk(it, 200f) })
        assertEquals(1f, shrunk(null, 200f))
    }

    @Test
    fun `only a network that does not answer counts as no connection`() {
        val cases = listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED to true,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT to true,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS to false,
            PlaybackException.ERROR_CODE_DECODING_FAILED to false,
        )
        for ((code, offline) in cases) assertEquals(offline, isOffline(code), "$code")
    }
}
