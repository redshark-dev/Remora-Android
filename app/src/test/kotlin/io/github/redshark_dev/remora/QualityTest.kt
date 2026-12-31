package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class QualityTest {
    private val wide = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144).map { Picture("a", it, (it * 16 + 8) / 9, it) }
    private val phone = Limit("a", null, null, 1080, 2400)
    private val mini = phone.copy(width = 226, height = 126)

    private fun Limit.best(pictures: List<Picture> = wide) = allowed(pictures).maxOf { it.quality }

    @Test
    fun `the name of a stream tells its video and quality`() {
        assertEquals(Picture("aqz-KE-bpKQ", 1080, 1920, 960), picture("aqz-KE-bpKQ 303 1080", 1920, 960))
        assertEquals(Picture("aqz-KE-bpKQ", 720, 720, 1280), picture("aqz-KE-bpKQ 302", 720, 1280))
        for (name in listOf(null, "", "3")) assertEquals(720, picture(name, 1280, 720).quality, "$name")
    }

    @Test
    fun `loads no more than the screen shows and the network may`() {
        val cases = listOf(
            phone to 1080,
            phone.copy(width = 2400, height = 1080) to 1080,
            phone.copy(width = 1440, height = 3200) to 1440,
            phone.copy(cap = 720) to 720,
            phone.copy(cap = 100) to 144,
            mini to 144,
            mini.copy(width = 700, height = 394) to 480,
            mini.copy(cap = 720) to 144,
            phone.copy(width = 9000, height = 9000) to 2160,
        )
        for ((limit, best) in cases) {
            assertEquals(best, limit.best(), "$limit")
            assertEquals(144, limit.allowed(wide).minOf { it.quality }, "$limit")
        }
        val tall = wide.map { it.copy(width = it.height, height = it.width) }
        assertEquals(1080, phone.best(tall))
        assertEquals(480, phone.copy(cap = 480).best(tall))
    }

    @Test
    fun `a choice is all that loads, for its video only`() {
        for (limit in listOf(phone, mini, phone.copy(cap = 720))) {
            assertEquals(setOf(1440), limit.copy(chosen = 1440).allowed(wide).map { it.quality }.toSet())
            assertEquals(limit.best(), limit.copy(video = "b", chosen = 1440).best())
            assertEquals(limit.best(), limit.copy(chosen = 4320).best())
        }
        assertEquals(emptySet(), phone.allowed(emptyList()))
    }

    @Test
    fun `what is loaded makes way for a choice and for a sharper picture`() {
        val (sharp, middle, coarse) = listOf(1080, 720, 144).map { quality -> wide.first { it.quality == quality } }
        assertEquals(listOf(true, false, false), listOf(coarse, middle, sharp).map { phone.drops(it, middle) })
        assertEquals(listOf(true, false, true), listOf(coarse, middle, sharp).map { phone.copy(chosen = 720).drops(it, middle) })
    }

    @Test
    fun `tells the megabytes of a minute`() {
        assertEquals(listOf("0.6", "4.7", "450.0"), listOf(80_000, 627_000, 60_000_000).map(::megabytesPerMinute))
    }
}
