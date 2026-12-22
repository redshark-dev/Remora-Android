package io.github.redshark_dev.remora.youtube

import java.util.concurrent.CompletableFuture
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.w3c.dom.Element

class PlayerResponseTest {
    @Test
    fun `finds the video in a link`() {
        mapOf(
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ" to "aqz-KE-bpKQ",
            "https://m.youtube.com/watch?list=PL1&v=aqz-KE-bpKQ&t=10s" to "aqz-KE-bpKQ",
            "Look: https://youtu.be/aqz-KE-bpKQ?si=abc cool" to "aqz-KE-bpKQ",
            "https://youtube.com/shorts/aqz-KE-bpKQ" to "aqz-KE-bpKQ",
            "https://www.youtube.com/live/aqz-KE-bpKQ" to "aqz-KE-bpKQ",
            "https://www.youtube.com/watch?v=aqz-KE-bpKQtoolong" to null,
            "https://www.youtube.com/@channel" to null,
            "hello world" to null,
        ).forEach { (text, id) -> assertEquals(id, videoId(text), text) }
    }

    @Test
    fun `offers one stream per codec and quality with its fallback server`() {
        val video = videoIn(
            response(
                """{"itag":303,"mimeType":"video/webm; codecs=\"vp9\"","width":1920,"height":1080,"fps":60,$STREAM}""",
                """{"itag":302,"mimeType":"video/webm; codecs=\"vp9\"","width":1280,"height":720,"fps":60,$STREAM}""",
                """{"itag":335,"mimeType":"video/webm; codecs=\"vp9.2\"","width":1920,"height":1080,"fps":60,$HDR,$STREAM}""",
                """{"itag":299,"mimeType":"video/mp4; codecs=\"avc1.64002A\"","width":1920,"height":1080,"fps":60,$STREAM}""",
                """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","audioSampleRate":"48000",$STREAM}""",
                """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","isDrc":true,$STREAM}""",
                """{"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","audioTrack":{"audioIsDefault":true},$STREAM}""",
                """{"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","audioTrack":{"audioIsDefault":false},$STREAM}""",
            ),
        )
        assertEquals("https://i.ytimg.com/large.jpg", video.thumbnail)

        val mpd = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(video.dash.byteInputStream())
        val sets = mpd.elements("AdaptationSet").map { set -> set.elements("Representation").map { it.getAttribute("id") } }
        assertEquals(listOf(listOf("303", "302"), listOf("299"), listOf("251"), listOf("140")), sets)

        val first = mpd.elements("Representation").first()
        assertEquals("229-1334", first.elements("SegmentBase").single().getAttribute("indexRange"))
        assertEquals("0-228", first.elements("Initialization").single().getAttribute("range"))
        assertEquals(
            listOf(
                "https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5",
                "https://rr5---sn-b.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5",
            ),
            first.elements("BaseURL").map { it.textContent },
        )
    }

    @Test
    fun `passes on why YouTube refuses a video`() {
        val refusal = """{"playabilityStatus":{"status":"ERROR","reason":"This video is private"}}"""
        assertEquals("This video is private", assertFailsWith<Unplayable> { videoIn(refusal) }.message)
        assertFailsWith<Unplayable> { videoIn(response()) }
    }

    private fun videoIn(response: String) = videoIn(response) { CompletableFuture.completedFuture(it.first()) }

    private fun response(vararg formats: String) =
        """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","lengthSeconds":"313","thumbnail":{"thumbnails":[
            {"url":"https://i.ytimg.com/small.jpg","width":320},{"url":"https://i.ytimg.com/large.jpg","width":1280}]}},
            "streamingData":{"adaptiveFormats":[${formats.joinToString()}]}}"""

    private fun org.w3c.dom.Node.elements(tag: String): List<Element> {
        val nodes = if (this is Element) getElementsByTagName(tag) else (this as org.w3c.dom.Document).getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private companion object {
        const val STREAM = """"bitrate":1000,"initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5""""
        const val HDR = """"colorInfo":{"transferCharacteristics":"COLOR_TRANSFER_CHARACTERISTICS_SMPTEST2084"}"""
    }
}
