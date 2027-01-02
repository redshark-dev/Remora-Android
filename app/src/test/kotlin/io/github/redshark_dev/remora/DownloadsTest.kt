package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Part
import io.github.redshark_dev.remora.youtube.Refused
import java.io.File
import java.io.IOException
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

    private fun caption(language: String) =
        """{"baseUrl":"https://www.youtube.com/api/timedtext?lang=$language","name":{"simpleText":"$language"},"vssId":".$language","languageCode":"$language"}"""

    private fun format(itag: Int, type: String, size: Int) =
        """{"itag":$itag,$type,"bitrate":1000,"initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
        "url":"https://rr2---sn-a.googlevideo.com/videoplayback?itag=$itag&lmt=$lmt&clen=$size"}"""

    private var refused = "tlang"
    private var marked: String? = "[]"
    private val youtube = youtube { asked ->
        if ("sponsor.ajay.app" in asked) marked ?: throw IOException()
        else if ("timedtext" in asked) if (refused in asked) "" else """{"events":[{"tStartMs":1,"dDurationMs":2,"segs":[{"utf8":"Hi"}]}]}"""
        else """{"responseContext":{"visitorData":"v"},"playabilityStatus":{"status":"OK"},
        "videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"9","thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/a.jpg","width":320}]}},
        "captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[${caption("de")},${caption("en")}]}},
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

    private fun load(parts: Int = Int.MAX_VALUE, quality: Int = 720, marked: Boolean = true) = runBlocking {
        val (video, copy) = copies.begin("a", quality, marked) { it.captions }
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
    fun `another quality deletes only the files that differ`() {
        load()
        load(quality = Copy.SOUND_ONLY)
        assertEquals(listOf(false, true), listOf(Copy.PICTURE, Copy.SOUND).map { copies.file("a", it).exists() })
        assertEquals(setOf(Copy.SOUND), copies.whole("a")?.files?.keys)
    }

    @Test
    fun `captions that fail are missing until the next try`() {
        refused = "lang=en"
        load()
        assertEquals(setOf(".de"), copies.captions("a").keys)
        refused = "lang=de"
        load()
        assertEquals(setOf(".de", ".en"), copies.captions("a").keys)
        assertEquals("Hi", copies.captions("a").getValue(".en").single().text)
    }

    private fun marks(until: Int) = """[{"videoID":"a","segments":[{"category":"sponsor","segment":[1,$until]}]}]"""

    @Test
    fun `parts stay with the download until the service tells others`() {
        marked = marks(9)
        load(marked = false)
        assertEquals(emptyList(), copies.parts("a"))
        load()
        val first = listOf(Part("sponsor", 1_000, 9_000))
        assertEquals(first, copies.parts("a"))

        marked = null
        load()
        assertFailsWith<IOException> { copies.askParts("a") }
        assertEquals(first, copies.parts("a"))

        marked = marks(8)
        copies.askParts("a")
        assertEquals(listOf(Part("sponsor", 1_000, 8_000)), copies.parts("a"))
        marked = "[]"
        copies.askParts("a")
        assertEquals(emptyList(), copies.parts("a"))
    }

    @Test
    fun `parts of a video that is not downloaded leave no file`() {
        marked = marks(9)
        assertEquals(1, copies.askParts("a").size)
        assertEquals(emptyList<File>(), folder.listFiles()!!.toList())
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
        for ((size, text) in listOf(0L to "0 MB", 1L to "1 MB", 94_300_000L to "94 MB", 999_400_000L to "999 MB", 999_600_000L to "1.0 GB", 1_440_000_000L to "1.4 GB", 9_960_000_000L to "10 GB", 38_200_000_000L to "38 GB")) assertEquals(text, bytes(size))
    }

    @Test
    fun `names a file so that every storage takes it`() {
        for ((title, name) in listOf("Was ist das? | Teil 1/2" to "Was ist das Teil 1 2", "AC/DC: \"Live\"\n" to "AC DC Live", ".NET in 100 s" to "NET in 100 s", "Ärger 🎉" to "Ärger 🎉", "???" to "")) assertEquals(name, fileName(title))
    }

    @Test
    fun `an export that stops before the end of a file is not whole`() {
        assertEquals(listOf(true, true, true, false, false), listOf(59_980_000L to 60_000_000L, 59_000_000L to 60_000_000L, 59_980_000L to 0L, 57_000_000L to 60_000_000L, 0L to 60_000_000L).map { (last, length) -> atEnd(last, length) })
    }
}
