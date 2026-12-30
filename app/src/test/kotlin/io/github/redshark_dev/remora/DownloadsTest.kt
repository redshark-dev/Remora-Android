package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Refused
import java.io.File
import java.net.HttpURLConnection
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class DownloadsTest {
    private val folder = createTempDirectory().toFile()
    private var lmt = 1
    private val picture = ByteArray((Copies.PART * 2 + 5).toInt()) { it.toByte() }
    private val sound = ByteArray(7) { it.toByte() }
    private val ranges = mutableListOf<String>()
    private var code = 206

    private fun format(itag: Int, type: String, size: Int) =
        """{"itag":$itag,$type,"bitrate":1000,"initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
        "url":"https://rr2---sn-a.googlevideo.com/videoplayback?itag=$itag&lmt=$lmt&clen=$size"}"""

    private val youtube = youtube {
        """{"responseContext":{"visitorData":"v"},"playabilityStatus":{"status":"OK"},
        "videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"9","thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/a.jpg","width":320}]}},
        "streamingData":{"adaptiveFormats":[
            ${format(136, """"mimeType":"video/mp4; codecs=\"avc1.4D401F\"","width":1280,"height":720,"fps":30,"qualityLabel":"720p"""", picture.size)},
            ${format(251, """"mimeType":"audio/webm; codecs=\"opus\"","audioSampleRate":"48000"""", sound.size)}]}}"""
    }

    private val copies = Copies(folder, youtube) { url ->
        object : HttpURLConnection(url) {
            var range: String? = null
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun setRequestProperty(key: String, value: String) {
                if (key == "Range") range = value.removePrefix("bytes=").also(ranges::add)
            }
            override fun getResponseCode() = if (range == null) 200 else code
            override fun getInputStream() = range.let { range ->
                if (range == null) return@let byteArrayOf(1).inputStream()
                val (from, last) = range.split('-').map(String::toInt)
                (if ("itag=136" in "$url") picture else sound).copyOfRange(from, last + 1).inputStream()
            }
        }
    }

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private fun load(parts: Int = Int.MAX_VALUE) = runBlocking {
        val (video, copy) = copies.begin("a", 720)
        for (part in 1..parts) if (!copies.part(video, copy, {}, {})) break
    }

    @Test
    fun `goes on in the same file as long as YouTube sends the same stream`() {
        load(1)
        assertNull(copies.whole("a"))
        // A part may end anywhere.
        copies.file("a", Copy.PICTURE).run { writeBytes(readBytes().copyOf(1_000)) }
        ranges.clear()
        load()
        assertEquals(listOf("1000-10486759", "10486760-20971524", "0-6"), ranges)
        assertContentEquals(picture, copies.file("a", Copy.PICTURE).readBytes())
        assertContentEquals(sound, copies.file("a", Copy.SOUND).readBytes())
        assertNotNull(copies.whole("a"))

        ranges.clear()
        lmt = 2
        load(1)
        assertEquals(listOf("0-10485759"), ranges)
        assertNull(copies.whole("a"))
        copies.delete("a")
        assertEquals(emptyList<File>(), folder.listFiles()!!.toList())
    }

    @Test
    fun `a refused part leaves what is there`() {
        load(1)
        code = 404
        assertFailsWith<Refused> { load() }
        assertEquals(Copies.PART, copies.loaded("a"))
    }

    @Test
    fun `the first wanted that still waits is next`() {
        val wanted = listOf("c" to 3L, "a" to 1L, "b" to 2L).map { (id, position) -> Kept(id, DOWNLOADS, "", "", 0, null, 0, position = position) }
        fun next(vararg stages: Stage) = nextOf(wanted, "abc".map(Char::toString).zip(stages.toList()) { id, stage -> id to Download(id, stage) }.toMap())
        assertEquals("a", next())
        assertEquals("b", next(Stage.Paused))
        assertEquals("c", next(Stage.Done, Stage.Failed, Stage.Waiting))
        assertNull(next(Stage.Done, Stage.Failed, Stage.Paused))
    }

    @Test
    fun `words a size`() {
        for ((size, text) in listOf(1L to "1 MB", 94_300_000L to "94 MB", 999_400_000L to "999 MB", 999_600_000L to "1.0 GB", 1_440_000_000L to "1.4 GB")) assertEquals(text, bytes(size))
    }
}
