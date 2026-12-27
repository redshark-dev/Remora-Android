package io.github.redshark_dev.remora

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Holds the code to the values of docs/design.md. */
class DesignTest {
    private val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun `spacing comes from the scale`() {
        // 48 dp is the height of a control something keeps clear of.
        val scale = setOf("0", "4", "8", "12", "16", "24", "48")
        val inVideos = scale + setOf("3", "6", "10")
        assertEquals(
            emptyList(),
            arguments("padding", "PaddingValues", "spacedBy").filter { (place, value) -> value !in if (place.startsWith("VideoEntry.kt")) inVideos else scale },
        )
    }

    @Test
    fun `corners come from the scale`() =
        assertEquals(emptyList(), arguments("RoundedCornerShape").filter { (_, value) -> value !in setOf("4", "8", "10", "12", "16") })

    @Test
    fun `type sizes stand in the theme`() =
        assertEquals(emptyList(), sources.filter { it.name != "Theme.kt" && Regex("""\.sp\b""") in it.readText() })

    @Test
    fun `no dots between texts`() =
        assertEquals(emptyList(), (sources + File("src/main/res/values/strings.xml")).filter { file -> file.readText().any { it in "·•" } })

    /** The dp values handed to these functions, with the line they stand in. */
    private fun arguments(vararg functions: String) = sources.flatMap { file ->
        val text = file.readText()
        Regex("""\b(${functions.joinToString("|")})\(""").findAll(text).flatMap { call ->
            var depth = 1
            val inside = text.drop(call.range.last + 1).takeWhile {
                if (it == '(') depth++ else if (it == ')') depth--
                depth > 0
            }
            val line = text.take(call.range.first).count { it == '\n' } + 1
            Regex("""([\d.]+)\.dp\b""").findAll(inside).map { "${file.name}:$line" to it.groupValues[1] }
        }
    }
}
