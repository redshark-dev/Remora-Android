package io.github.redshark_dev.remora

import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CrashTest {
    private val folder = createTempDirectory("crash").toFile()
    private val report = Report("1.3", "16", "Pixel 9", listOf("App started", "Video opened"), "IllegalStateException: Surface already released", listOf("at a0.b(Unknown:212)"))

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun `an error tells nothing of what was watched`() {
        val cases = listOf(
            IllegalStateException("Surface already released") to "IllegalStateException: Surface already released",
            IllegalStateException("Player is accessed on the wrong thread.\nCurrent thread: 'x'") to "IllegalStateException: Player is accessed on the wrong thread. Current…",
            IllegalStateException("No stream for dQw4w9WgXcQ at all") to "IllegalStateException: No stream for…",
            IllegalStateException("Opened https://youtu.be/dQw4w9WgXcQ") to "IllegalStateException: Opened…",
            IllegalStateException("Cannot play \"Never Gonna\"") to "IllegalStateException: Cannot play…",
            IndexOutOfBoundsException("Index 5 out of bounds for length 3") to "IndexOutOfBoundsException: Index 5 out of bounds for length 3",
            NoSuchElementException("Key Never Gonna is missing in the map.") to "java.util.NoSuchElementException",
            IllegalArgumentException("Key Never Gonna was already used") to "IllegalArgumentException",
            IOException("Never Gonna") to "java.io.IOException",
            IllegalStateException() to "IllegalStateException",
        )
        for ((error, told) in cases) assertEquals(told, error.told())
    }

    @Test
    fun `places can be traced back with the mapping`() {
        val error = IllegalStateException().apply {
            stackTrace = arrayOf(
                StackTraceElement("a0", "b", "r8-map-id-5175", 12),
                StackTraceElement("android.os.Handler", "dispatchMessage", "Handler.java", 106),
                StackTraceElement("a1", "c", null, -1),
            )
        }
        assertEquals(listOf("at a0.b(Unknown:12)", "at android.os.Handler.dispatchMessage(Handler.java:106)", "at a1.c(Unknown:-1)"), error.places())
    }

    @Test
    fun `the first cause counts`() {
        val first = IllegalStateException("first")
        assertEquals(first, RuntimeException("Never Gonna", IOException(first)).root())
    }

    @Test
    fun `a report survives being stored`() {
        for (case in listOf(report, report.copy(steps = emptyList(), places = emptyList()))) assertEquals(case, Report.of(case.text))
        for (broken in listOf("", report.text.substringBefore("Error"), "a\n\nb\n\nc")) assertNull(Report.of(broken), broken)
    }

    @Test
    fun `the notice comes once per crash and the report stays`() = runTest {
        Crashes(folder).keep(report, starting = false)
        val next = Crashes(folder)
        next.look()
        assertTrue(next.notice)
        next.dismiss()
        assertFalse(next.notice)

        val later = Crashes(folder)
        later.look()
        assertFalse(later.notice)
        assertEquals(report, later.last)

        later.keep(report, starting = false)
        val newest = report.copy(version = "1.4")
        later.keep(newest, starting = false)
        val last = Crashes(folder)
        last.look()
        assertTrue(last.notice)
        assertEquals(newest, last.last)
    }

    @Test
    fun `a crash at the start holds the app back until it was seen`() = runTest {
        val crashes = Crashes(folder)
        assertFalse(crashes.atStart())
        crashes.keep(report, starting = true)
        assertTrue(crashes.atStart())
        crashes.dismiss()
        assertFalse(crashes.atStart())
        crashes.keep(report, starting = true)
        crashes.keep(report, starting = false)
        assertFalse(crashes.atStart())
    }

    @Test
    fun `without a crash there is nothing`() = runTest {
        val crashes = Crashes(folder)
        crashes.look()
        assertNull(crashes.last)
        assertFalse(crashes.notice)
    }
}
