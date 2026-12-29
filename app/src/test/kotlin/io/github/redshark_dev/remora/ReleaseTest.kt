package io.github.redshark_dev.remora

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseTest {
    private fun release(version: String, vararg names: String, draft: Boolean = false) =
        """{"draft":$draft,"assets":[${names.ifEmpty { arrayOf("remora-video-$version.apk", "SHA256SUMS.txt", "whats-new.json") }.joinToString { """{"name":"$it","browser_download_url":"https://host/$version/$it"}""" }}]}"""

    private fun newest(vararg releases: String) = newestRelease(releases.joinToString(prefix = "[", postfix = "]"))?.version

    @Test
    fun `the newest release that is complete counts`() {
        val old = release("0.9.0")
        val cases = listOf(
            listOf(release("0.10.0"), old) to "0.10.0",
            listOf(old, release("0.10.0")) to "0.10.0",
            listOf(release("1.0.0", draft = true), old) to "0.9.0",
            listOf(release("1.0.0", "remora-video-1.0.0.apk", "SHA256SUMS.txt"), old) to "0.9.0",
            listOf(release("7.0.0", "remora-music-7.0.0.apk", "SHA256SUMS.txt", "whats-new.json"), old) to "0.9.0",
            emptyList<String>() to null,
        )
        for ((releases, version) in cases) assertEquals(version, newest(*releases.toTypedArray()), "$releases")
    }

    @Test
    fun `its files are found by their names`() {
        val found = newestRelease("[${release("0.2.0")}]")!!
        assertEquals("https://host/0.2.0/remora-video-0.2.0.apk", found.apk)
        assertEquals("https://host/0.2.0/SHA256SUMS.txt", found.sums)
        assertEquals("https://host/0.2.0/whats-new.json", found.news)
    }

    @Test
    fun `versions count by their numbers`() {
        val cases = listOf(("0.1.1" to "0.1.0") to true, ("0.10.0" to "0.9.9") to true, ("1.0.0" to "0.99.99") to true, ("0.1.0" to "0.1.0") to false, ("0.1.0" to "0.1.1") to false)
        for ((versions, newer) in cases) assertEquals(newer, versions.first newerThan versions.second, "$versions")
    }

    @Test
    fun `the sum belongs to the file`() {
        val sums = "aa11  other.apk\nBB22  remora-video-0.1.1.apk\ncc33 *binary.apk\n"
        for ((file, sum) in listOf("remora-video-0.1.1.apk" to "bb22", "binary.apk" to "cc33", "0.1.1.apk" to null)) assertEquals(sum, sumOf(file, sums), file)
    }

    @Test
    fun `GitHub is asked once a day`() {
        val day = 24 * 60 * 60 * 1000L
        val cases = listOf((0L to day) to true, (day to 2 * day - 1) to false, (day to 2 * day) to true, (9 * day to day) to true)
        for ((times, due) in cases) assertEquals(due, askAgain(times.first, times.second), "$times")
    }

    @Test
    fun `what is new in this version can be shown`() {
        val news = whatsNew(File("src/main/res/raw/whats_new.json").readText())
        assertTrue(news.changes.isNotEmpty() || news.fixed.isNotEmpty())
        for (change in news.changes) assertTrue(change.icon in changeIcons, change.icon)
    }

    @Test
    fun `what is new needs no fixes`() {
        val news = whatsNew("""{"version":"2.0.0","changes":[{"icon":"later","name":"A","about":"B"}]}""")
        assertEquals(listOf("2.0.0", "A", "B"), listOf(news.version) + news.changes.flatMap { listOf(it.name, it.about) })
        assertEquals(emptyList(), news.fixed)
    }
}
