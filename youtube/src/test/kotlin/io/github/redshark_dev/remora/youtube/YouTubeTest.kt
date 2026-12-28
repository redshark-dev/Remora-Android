package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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
        val video = youtube.video("aqz-KE-bpKQ")
        assertEquals("rr5---sn-b.googlevideo.com", video.server("rr2---sn-a.googlevideo.com"))
        assertEquals("rr2---sn-a.googlevideo.com", video.server("rr5---sn-b.googlevideo.com"))
        assertEquals("rr5---sn-c.googlevideo.com", video.server("rr5---sn-c.googlevideo.com"))
        done.countDown()
    }

    @Test
    fun `a request that hangs ends in an error`() {
        val release = CountDownLatch(1)
        val youtube = YouTube(limit = 1) { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode(): Int {
                    release.await()
                    return 200
                }
            }
        }
        assertFailsWith<IOException> { youtube.suggestions("q") }
        release.countDown()
    }

    @Test
    fun `asks for the country in English`() {
        val asked = mutableListOf<String>()
        val youtube = YouTube(country = { "AT" }) { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 500
                override fun getOutputStream() = object : ByteArrayOutputStream() {
                    override fun close() {
                        asked += toString()
                    }
                }
            }.also { asked += "$url" }
        }
        assertFailsWith<IOException> { youtube.search("q") }
        assertFailsWith<IOException> { youtube.suggestions("q") }
        assertContains(asked[1], """"hl":"en","gl":"AT"""")
        assertContains(asked[2], "&hl=en&gl=AT&")
    }

    private companion object {
        const val VISITOR = """{"responseContext":{"visitorData":"v"}}"""
        const val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"313"},
            "streamingData":{"adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5"}]}}"""
    }
}
