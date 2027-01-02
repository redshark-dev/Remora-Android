package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Line
import io.github.redshark_dev.remora.youtube.Track
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class CaptionsTest {
    @Test
    fun `lines that overlap stand below each other`() {
        val lines = listOf(Line(1_000, 3_000, "one"), Line(2_000, 4_000, "two"), Line(2_000, 4_000, "two"), Line(5_000, 5_000, "never"))
        val cases = listOf(999L to null, 1_000L to "one", 2_000L to "one\ntwo", 3_000L to "two", 4_000L to null, 5_000L to null)
        for ((position, text) in cases) assertEquals(text, lines.at(position), "at $position")
    }

    @Test
    fun `the usual languages are the one wished for and that of the video`() {
        val cases = listOf(
            Triple("en a.en de fr", "de-AT", "en") to "de en",
            Triple("a.en de-DE de", "de-AT", "en") to "de a.en",
            Triple("de de-AT a.de", "de-AT", "de") to "de-AT de",
            Triple("a.de de-CH fr", "de-AT", null) to "de-CH",
            Triple("en a.en", "en-US", "en") to "en",
            Triple("iw en", "he-IL", "en") to "iw en",
            Triple("ja fr", "de-AT", null) to "ja",
            Triple("zh-Hans zh-Hant", "zh-Hant-TW", null) to "zh-Hant",
            Triple("", "de-AT", null) to "",
        )
        for ((case, usual) in cases) {
            val (ids, wish, spoken) = case
            assertEquals(usual, tracks(ids).usual(Locale.forLanguageTag(wish), spoken).ids, "$case")
        }
    }

    @Test
    fun `all languages start with the chosen one and what is spoken`() {
        val tracks = tracks("sv ar a.en en de")
        assertEquals("sv de en a.en ar", tracks.sorted(listOf(tracks[0], tracks[4], tracks[3]), "en").ids)
        assertEquals("ar de en sv a.en", tracks.sorted(emptyList(), null).ids)
    }

    private fun tracks(ids: String) = ids.split(' ').filter { it.isNotEmpty() }.map { Track(it, it.removePrefix("a."), it.removePrefix("a."), it.startsWith("a."), "") }

    private val List<Track>.ids get() = joinToString(" ") { it.id }
}
