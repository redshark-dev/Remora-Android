package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class YouTubeTest {
    @Test
    fun `streams from the server that answers first`() {
        val done = CountDownLatch(1)
        val youtube = youtube({ if (it.host == "rr2---sn-a.googlevideo.com") done.await() }) { PLAYER }
        val video = youtube.video("aqz-KE-bpKQ")
        assertEquals("rr5---sn-b.googlevideo.com", video.server("rr2---sn-a.googlevideo.com"))
        assertEquals("rr2---sn-a.googlevideo.com", video.server("rr5---sn-b.googlevideo.com"))
        assertEquals("rr5---sn-c.googlevideo.com", video.server("rr5---sn-c.googlevideo.com"))
        done.countDown()
    }

    @Test
    fun `asks once more when YouTube wants a sign-in`() {
        val answers = mutableListOf(SIGN_IN, PLAYER)
        assertEquals("T", youtube { answers.removeFirst() }.video("aqz-KE-bpKQ").title)

        var asked = 0
        val refusing = youtube { asked++; SIGN_IN }
        assertEquals("Sign in", assertFailsWith<Unplayable> { refusing.video("aqz-KE-bpKQ") }.message)
        assertEquals(2, asked)
    }

    private fun youtube(beforeAnswer: (URL) -> Unit = {}, player: () -> String) = YouTube { url ->
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getResponseCode(): Int {
                beforeAnswer(url)
                return 200
            }
            override fun getInputStream() = (if (url.path.endsWith("visitor_id")) VISITOR else player()).byteInputStream()
        }
    }

    private companion object {
        const val SIGN_IN = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in"}}"""
        const val VISITOR = """{"responseContext":{"visitorData":"v"}}"""
        const val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"313"},
            "streamingData":{"adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5"}]}}"""
    }
}
