package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

class QuestionTest {
    @Test
    fun `the best offer goes on with what was typed, and nothing is offered twice`() {
        val offers = listOf("hik", "why hike", "Hiking", "hiking boots", "hike", "hikes")
        assertEquals("Hiking" to listOf("why hike", "hiking boots", "hike"), endings("hik", emptyList(), offers))
        assertEquals("hiking boots" to listOf("why hike", "hike", "hikes"), endings("hik", listOf("hiking"), offers))
        assertEquals(null to listOf("why hike"), endings("wy", emptyList(), listOf("why hike")))
        assertEquals(null to emptyList(), endings("", emptyList(), offers))
    }

    @Test
    fun `commas part what was typed`() =
        assertEquals(listOf("hiking", "old synthesizers", "chess"), listOf("hiking").and(" Hiking, old synthesizers,, chess "))
}
