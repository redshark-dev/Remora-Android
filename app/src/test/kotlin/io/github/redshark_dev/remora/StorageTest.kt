package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.Shelf.Disliked
import io.github.redshark_dev.remora.Shelf.Liked
import io.github.redshark_dev.remora.Shelf.Saved
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageTest {
    @Test
    fun `a tap switches its shelf and replaces the other thumb`() {
        val cases = listOf(
            Triple(emptySet(), Saved, setOf(Saved)),
            Triple(setOf(Saved, Liked), Saved, setOf(Liked)),
            Triple(setOf(Saved, Liked), Disliked, setOf(Saved, Disliked)),
            Triple(setOf(Disliked), Liked, setOf(Liked)),
            Triple(setOf(Liked), Liked, emptySet()),
        )
        for ((before, tap, after) in cases) assertEquals(after, before.tapped(tap), "$tap on $before")
    }
}
