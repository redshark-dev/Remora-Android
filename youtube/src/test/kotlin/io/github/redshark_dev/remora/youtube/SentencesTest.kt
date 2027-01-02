package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class SentencesTest {
    @Test
    fun `recorded lines are joined up to the end of a sentence`() {
        assertEquals(
            """
            4220 This is a 3.
            6060 It's sloppily written and rendered at an extremely low resolution of 28x28 pixels, but your brain has no trouble recognizing it as a 3.
            14340 And I want you to take a moment to appreciate how crazy it is that brains can do this so effortlessly.
            19700 I mean, this, this and this are also recognizable as 3s, even though the specific values of each pixel is very different from one image to the next.
            28900 The particular light-sensitive cells in your eye that are firing when you see this 3 are very different from the ones firing when you see this 3.
            """.trimIndent(),
            recorded("written"),
        )
    }

    @Test
    fun `a sentence can start within a line of automatic captions`() {
        assertEquals(
            """
            4280 This is a three.
            5800 It's sloppily written and rendered at an extremely low resolution of 28 by 28 pixels, but your brain has no trouble recognizing it as a three.
            14200 And I want you to take a moment to appreciate how crazy it is that brains can do this so effortlessly.
            19600 I mean, this, this, and this are also recognizable as threes, even though the specific values of each pixel is very different from one image to the next.
            28720 The particular light-sensitive cells in
            """.trimIndent(),
            recorded("automatic"),
        )
    }

    @Test
    fun `automatic captions without punctuation are split at the pauses`() {
        assertEquals(
            """
            33400 [Applause]
            34800 world truth be told uh I never graduated from college and uh this is the closest I've ever gotten to a college graduation
            47920 today I want to tell you three stories from my life that's it no big deal just three stories
            55760 the first story is about connecting the dots
            60760 I dropped out of Reed College after the first 6 months but then stayed around as a drop in for another 18 months or so before I really quit
            69200 so why' I drop out
            72159 it started before I was born my biological mother was a young unwed graduate student and she decided to put me up for adoption
            82159 she felt very strongly that I should be adopted by college graduates so everything was all set for me to be adopted at Birth by a lawyer and a his wife
            91720 except that when I popped out they decided at the last minute that they really wanted a girl
            97640 so my parents who were on a waiting list got a call in the middle of the night asking
            103159 we've got an unexpected baby boy do you want him they said of course my biological mother found out
            """.trimIndent(),
            recorded("unpunctuated"),
        )
    }

    @Test
    fun `where a sentence ends`() {
        val cases = listOf(
            listOf("So, you know --", "(Laughter)", "you get started.") to listOf("So, you know --", "(Laughter)", "you get started."),
            listOf("♪ You know the rules\nand so do I ♪", "♪ A full commitment ♪") to listOf("♪ You know the rules and so do I ♪", "♪ A full commitment ♪"),
            listOf("Mr. Smith has 3.5 m. He said", "\"Why?\" and left... again!", "Then \"No.\" Then") to listOf("Mr. Smith has 3.5 m.", "He said \"Why?\" and left... again!", "Then \"No.\"", "Then"),
            listOf("これは3です。これは、28ピクセル", "です。") to listOf("これは3です。", "これは、28ピクセル です。"),
        )
        for ((texts, sentences) in cases) {
            val lines = texts.mapIndexed { index, it -> Line(index * 1_000L, index * 1_000L + 1_000, it) }
            assertEquals(sentences, lines.sentences().map { it.text })
        }
        assertEquals(emptyList(), emptyList<Line>().sentences())
    }

    @Test
    fun `a long silence ends a sentence too`() =
        assertEquals(listOf(Sentence(0, "one two"), Sentence(6_000, "three")), listOf(Line(0, 1_000, "one"), Line(2_000, 3_000, "two"), Line(6_000, 7_000, "three")).sentences())

    private fun recorded(name: String) = linesIn(javaClass.getResource("/captions/$name.json")!!.readText()).sentences().joinToString("\n") { "${it.from} ${it.text}" }
}
