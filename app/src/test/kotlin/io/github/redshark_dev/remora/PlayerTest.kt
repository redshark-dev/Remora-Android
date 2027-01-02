package io.github.redshark_dev.remora

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.upstream.Loader.UnexpectedLoaderException
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerTest {
    @Test
    fun `controls a video shows while locked wait for unlocking`() {
        val lock = Lock().apply { on = true }
        val controls = Controls(lock, shown = false).apply { shown = true }
        assertFalse(controls.shown)
        lock.on = false
        assertTrue(controls.shown)
    }

    @Test
    fun `the picture fills one side of the window and is centred on the other`() {
        assertEquals(Rect(200f, 0f, 1800f, 900f), fit(Size(2000f, 900f), 16f / 9))
        assertEquals(Rect(0f, 500f, 900f, 1500f), fit(Size(900f, 2000f), 0.9f))
    }

    @Test
    fun `a Short fills the window and loses at most a tenth on each side`() {
        val upright = 9f / 16
        assertEquals(Rect(-112.5f, 0f, 1012.5f, 2000f), fill(Size(900f, 2000f), upright))
        assertEquals(Rect(0f, 0f, 900f, 1600f), fill(Size(900f, 1600f), upright))
        assertEquals(Rect(-112.5f, 50f, 1012.5f, 2050f), fill(Size(900f, 2100f), upright))
        assertEquals(Rect(0f, 550f, 900f, 1450f), fill(Size(900f, 2000f), 1f))
        assertEquals(Rect(350f, 0f, 1250f, 1600f), fill(Size(1600f, 1600f), upright))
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
    fun `the glow takes the average of 3 by 2 fields`() {
        val rows = listOf("RRGGBB", "RRGGBB", "KWKKWW", "KWKKWW")
        val named = mapOf('R' to 0xFFFF0000, 'G' to 0xFF00FF00, 'B' to 0xFF0000FF, 'K' to 0xFF000000, 'W' to 0xFFFFFFFF)
        val pixels = rows.joinToString("").map { named.getValue(it).toInt() }.toIntArray()
        assertEquals(listOf(0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFF7F7F7F, 0xFF000000, 0xFFFFFFFF).map { it.toInt() }, fields(pixels, 6))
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
    fun `a turn while the picture moves counts once it stands`() {
        val cases = listOf(
            listOf(0) to 0,
            listOf(90) to -1,
            listOf(0, 270) to null,
            listOf(0, 45) to 0,
        )
        for ((meanwhile, then) in cases) {
            val posture = Posture()
            posture.sense(270)
            assertEquals(1, posture.turned(moving = false))
            for (degrees in meanwhile) {
                posture.sense(degrees)
                assertEquals(null, posture.turned(moving = true))
            }
            assertEquals(then, posture.turned(moving = false), "$meanwhile")
            assertEquals(null, posture.turned(moving = false), "$meanwhile again")
        }
    }

    @Test
    fun `a phone held still near a limit does not turn back and forth`() {
        val posture = Posture()
        fun turns(vararg degrees: Int) = degrees.toList().mapNotNull {
            posture.sense(it)
            posture.turned(moving = false)
        }
        assertEquals(emptyList(), turns(28, 33, 29, 31, 30, 32))
        assertEquals(listOf(-1), turns(58, 61, 59, 60, 57, 62))
        assertEquals(listOf(0), turns(32, 29, 31, 30, 33, 28))
    }

    @Test
    fun `only the quarter at a side changes what is set for it`() {
        val cases = listOf(0f to Side.Volume, 0.24f to Side.Volume, 0.26f to Side.Off, 0.5f to Side.Off, 0.74f to Side.Off, 0.76f to Side.Brightness, 1f to Side.Brightness)
        for ((x, side) in cases) assertEquals(side, sideAt(x, Side.Volume, Side.Brightness), "$x")
    }

    @Test
    fun `2 fingers fill the screen first, stick there and then go on to 4 times`() {
        val frame = Frame(Size(2400f, 1080f), 16f / 9, 0f)
        val cases = listOf(0.5f to 1f, 1f to 1f, 1.1f to 1.1f, 1.25f to 1.25f, 1.4f to 1.25f, 2.3f to 2f, 9f to 4f)
        for ((way, scale) in cases) assertEquals(scale, frame.snap(way), 0.001f, "$way")
        for (scale in listOf(1f, 1.1f, 1.25f, 2f, 4f)) {
            assertEquals(scale, frame.scale(frame.level(scale)), 0.001f)
            assertEquals(scale, frame.snap(frame.way(scale)), 0.001f)
        }
        assertEquals(1.5f, Frame(Size(1600f, 900f), 16f / 9, 0f).snap(1.5f), 0.001f)
    }

    @Test
    fun `a zoomed picture leaves no room empty and stays below the fingers`() {
        val room = Size(2400f, 1080f)
        val frame = Frame(room, 16f / 9, 0f)
        assertEquals(fit(room, 16f / 9), frame.at(0f, Offset(500f, 500f)))
        assertEquals(Rect(0f, -135f, 2400f, 1215f), frame.at(1f, Offset.Zero))
        assertEquals(Offset.Zero, frame.at(2f, Offset(-9_999f, -9_999f)).run { bottomRight - Offset(room.width, room.height) })
        // A film of 21:9 inside 16:9 fills the screen without its bars.
        val film = Frame(room, 16f / 9, 0.12f).at(1f, Offset.Zero)
        assertEquals(1080f, film.height * (1 - 2 * 0.12f), 0.01f)
        val focus = Offset(1500f, 600f)
        val before = frame.at(1.5f, Offset.Zero)
        val after = frame.at(2f, frame.follow(1.5f, 2f, Offset.Zero, focus, Offset.Zero))
        assertEquals((focus.x - before.left) / before.width, (focus.x - after.left) / after.width, 0.001f)
        assertEquals((focus.y - before.top) / before.height, (focus.y - after.top) / after.height, 0.001f)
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
    fun `a stream is behind once it is further back than it starts`() {
        assertEquals(0, behind(C.TIME_UNSET, 15_000))
        assertEquals(0, behind(14_000, 15_000))
        assertEquals(0, behind(20_000, 15_000))
        assertEquals(134_000, behind(149_000, 15_000))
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
    fun `a tall video loses its top and bottom on the way to a square`() {
        val large = Rect(0f, 0f, 900f, 1600f)
        val slot = Rect(0f, 0f, 100f, 100f)
        assertEquals(listOf(large, slot), listOf(0f, 1f).map { shrink(large, slot, it, 9f / 16) })
        val half = shrink(large, slot, 0.5f, 9f / 16)
        assertEquals(850f, half.height)
        assertTrue(half.width > half.height * 9 / 16)
        assertEquals(Rect(0f, -50f, 100f, 150f), cover(slot, 0.5f))
        assertEquals(Rect(-50f, 0f, 150f, 100f), cover(slot, 2f))
    }

    @Test
    fun `a wide video keeps its shape on the way`() {
        val half = shrink(Rect(0f, 0f, 1600f, 900f), Rect(0f, 0f, 160f, 90f), 0.5f, 16f / 9)
        assertEquals(half, cover(half, 16f / 9))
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

    @Test
    fun `only an error while parsing counts as a damaged part`() {
        val cases = listOf(
            UnexpectedLoaderException(IllegalStateException("No valid varint length mask found")) to true,
            ParserException.createForMalformedContainer(null, null) to true,
            FileNotFoundException() to false,
            IOException() to false,
            IllegalStateException() to false,
        )
        for ((cause, damaged) in cases) assertEquals(damaged, isDamaged(RuntimeException(cause)), "$cause")
    }
}
