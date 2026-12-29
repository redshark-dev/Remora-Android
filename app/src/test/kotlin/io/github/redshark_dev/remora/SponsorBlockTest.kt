package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.PartKind.Intro
import io.github.redshark_dev.remora.PartKind.Sponsor
import kotlin.test.Test
import kotlin.test.assertEquals

class SponsorBlockTest {
    private fun part(from: Long, until: Long, kind: PartKind = Sponsor) = Segment(kind, from, until)

    @Test
    fun `parts that overlap are skipped at once and short ones play`() {
        val cases = listOf(
            listOf(part(20_000, 30_000), part(0, 10_000)) to listOf(part(0, 10_000), part(20_000, 30_000)),
            listOf(part(0, 10_000, Intro), part(8_000, 20_000), part(20_000, 25_000)) to listOf(part(0, 25_000, Intro)),
            listOf(part(0, 30_000), part(5_000, 10_000, Intro)) to listOf(part(0, 30_000)),
            listOf(part(0, 4_999), part(10_000, 14_000), part(13_000, 15_000)) to listOf(part(10_000, 15_000)),
        )
        for ((parts, joined) in cases) assertEquals(joined, parts.joined())
    }

    @Test
    fun `a seek stays in a part only past its start and before the end of the video`() {
        val part = part(10_000, 20_000)
        for ((position, around) in listOf(9_999L to null, 10_000L to null, 10_001L to part, 18_999L to part, 19_000L to null, 19_003L to null, 20_000L to null)) {
            assertEquals(around, listOf(part).around(position, 19_000), "$position")
        }
    }

    @Test
    fun `position and length meet at the end without the parts`() {
        val parts = listOf(part(10_000, 20_000), part(50_000, 60_500))
        val cases = listOf(5_000L to 5_000L, 15_000L to 10_000L, 20_000L to 10_000L, 40_000L to 30_000L, 60_000L to 40_000L)
        for ((position, without) in cases) assertEquals(without, parts.without(position), "$position")
    }

    @Test
    fun `each part has room for a dot and what is left of the line is longer than one`() {
        val whole = listOf(0f to 300f)
        val chapters = listOf(0f to 98f, 100f to 300f)
        val cases = listOf(
            (listOf(100f to 200f) to whole) to listOf(100f to 200f),
            (listOf(100f to 101f) to whole) to listOf(96.5f to 104.5f),
            (listOf(0f to 0.1f, 299.9f to 300f) to whole) to listOf(0f to 8f, 292f to 300f),
            (listOf(100f to 101f, 106f to 107f, 120f to 121f) to whole) to listOf(96.5f to 110.5f, 116.5f to 124.5f),
            (listOf(101f to 150f) to chapters) to listOf(98f to 150f),
            (listOf(50f to 97f) to chapters) to listOf(50f to 100f),
            (listOf(99f to 150f) to chapters) to listOf(98f to 150f),
        )
        for ((given, rows) in cases) assertEquals(rows, rows(given.first, given.second, 2f, 3f), "$given")
    }

    @Test
    fun `the line goes on beside the rows`() {
        val rows = listOf(0f to 10f, 40f to 60f)
        for ((piece, left) in listOf((0f to 100f) to listOf(10f to 40f, 60f to 100f), (45f to 50f) to emptyList(), (15f to 30f) to listOf(15f to 30f))) {
            assertEquals(left, piece.beside(rows), "$piece")
        }
    }

    @Test
    fun `the gaps between dots and to the line are the same`() {
        assertEquals(listOf(4f), (0f to 8f).dots(2f, 3f, 2f))
        assertEquals(listOf(4f, 9f, 14f), (0f to 18f).dots(2f, 3f, 2f))
        assertEquals(listOf(3.5f, 9f, 14.5f), (0f to 18f).dots(2f, 3f, 4f))
    }
}
