package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals

class YouTubeTest {
    @Test
    fun `streams from the server that answers first`() {
        val done = CountDownLatch(1)
        val youtube = YouTube { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getResponseCode(): Int {
                    if (url.host == "rr2---sn-a.googlevideo.com") done.await()
                    return 200
                }
                override fun getInputStream() = (if (url.path.endsWith("visitor_id")) VISITOR else PLAYER).byteInputStream()
            }
        }
        val servers = Regex("""serviceLocation="([^"]+)"""").findAll(youtube.video("aqz-KE-bpKQ").dash).map { it.groupValues[1] }
        assertEquals(listOf("rr5---sn-b.googlevideo.com", "rr2---sn-a.googlevideo.com"), servers.toList())
        done.countDown()
    }

    private companion object {
        const val VISITOR = """{"responseContext":{"visitorData":"v"}}"""
        const val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","lengthSeconds":"313"},
            "streamingData":{"adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5"}]}}"""
    }
}
