package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class YouTubeTest {
    @Test
    fun `streams from the first server with a usable answer`() {
        val video = video()
        val hanging = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        fun ask(host: String) = video.open(host, {}) { server ->
            if (server == ASSIGNED && stopped.count > 0) {
                try {
                    hanging.await()
                } finally {
                    stopped.countDown()
                }
            }
            server
        }
        assertEquals(OTHER, ask(ASSIGNED))
        stopped.await()
        assertEquals(OTHER, ask(ASSIGNED))
        assertEquals(ASSIGNED, ask(OTHER))
        assertEquals("rr5---sn-c.googlevideo.com", ask("rr5---sn-c.googlevideo.com"))
    }

    @Test
    fun `a refusal never wins`() {
        val refused = CountDownLatch(1)
        assertEquals(
            ASSIGNED,
            video().open(ASSIGNED, {}) { server ->
                if (server == OTHER) {
                    refused.countDown()
                    throw Refused("403")
                }
                refused.await()
                server
            },
        )
        assertEquals("403", assertFailsWith<Refused> { video().open(ASSIGNED, {}) { throw Refused("403") } }.message)
    }

    @Test
    fun `an answer that comes too late is closed`() {
        val won = CountDownLatch(1)
        val closed = CompletableFuture<String>()
        val first = video().open(ASSIGNED, closed::complete) { server ->
            if (server == ASSIGNED) {
                try {
                    won.await()
                } catch (_: InterruptedException) {
                }
            }
            server
        }
        assertEquals(OTHER, first)
        assertEquals(ASSIGNED, closed.get())
    }

    @Test
    fun `an interrupted request stops all servers`() {
        val asked = CountDownLatch(2)
        val stopped = CountDownLatch(2)
        val failure = CompletableFuture<Throwable>()
        val video = video()
        val request = thread {
            try {
                video.open(ASSIGNED, {}) {
                    asked.countDown()
                    try {
                        CountDownLatch(1).await()
                    } finally {
                        stopped.countDown()
                    }
                }
            } catch (e: IOException) {
                failure.complete(e)
            }
        }
        asked.await()
        request.interrupt()
        stopped.await()
        assertIs<InterruptedIOException>(failure.get())
    }

    private fun video() = YouTube { url ->
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getResponseCode() = 200
            override fun getInputStream() = (if (url.path.endsWith("visitor_id")) VISITOR else PLAYER).byteInputStream()
        }
    }.video("aqz-KE-bpKQ")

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
        const val ASSIGNED = "rr2---sn-a.googlevideo.com"
        const val OTHER = "rr5---sn-b.googlevideo.com"
        const val VISITOR = """{"responseContext":{"visitorData":"v"}}"""
        const val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"313"},
            "streamingData":{"adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5"}]}}"""
    }
}
