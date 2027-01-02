package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YouTubeTest {
    @Test
    fun `streams from the first server with a usable answer`() {
        val video = video()
        val hanging = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        fun ask(host: String) = video.open(at(host), {}) { url ->
            val server = URI(url).host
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
            video().open(at(ASSIGNED), {}) { url ->
                val server = URI(url).host
                if (server == OTHER) {
                    refused.countDown()
                    throw Refused("503", 503)
                }
                refused.await()
                server
            },
        )
        assertEquals("503", assertFailsWith<Refused> { video().open(at(ASSIGNED), {}) { throw Refused("503", 503) } }.message)
    }

    @Test
    fun `an answer that comes too late is closed`() {
        val won = CountDownLatch(1)
        val closed = CompletableFuture<String>()
        val first = video().open(at(ASSIGNED), closed::complete) { url ->
            val server = URI(url).host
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
                video.open(at(ASSIGNED), {}) {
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

    @Test
    fun `a visitor served to the end is kept and not checked again`() {
        val servers = Servers()
        servers.youtube().video(ID).check()
        assertEquals("v1", servers.visitor)
        servers.asked.clear()
        servers.youtube().video(ID).check()
        assertEquals(listOf("player v1"), servers.asked)
    }

    @Test
    fun `warming up reaches YouTube with and without a kept visitor`() {
        for ((kept, path) in listOf("v0" to "/generate_204", null to "/youtubei/v1/visitor_id")) {
            val servers = Servers(kept)
            servers.youtube().warmUp()
            assertEquals("www.youtube.com$path", servers.reached.poll(10, TimeUnit.SECONDS))
            assertEquals(kept, servers.visitor)
        }
    }

    @Test
    fun `a bad new visitor is replaced before the video gets to the refused part`() {
        val servers = Servers(bad = setOf("v1", "v2"))
        val video = servers.youtube().video(ID)
        video.check()
        assertEquals("v3", servers.visitor)
        assertEquals("v3", video.open(video.address, {}, servers::stream))
    }

    @Test
    fun `a refused stream goes on with another visitor, again and again`() {
        val servers = Servers(kept = "v0", bad = setOf("v0"))
        val video = servers.youtube().video(ID)
        assertEquals("v1", video.open(video.address, {}, servers::stream))
        assertEquals("v1", servers.visitor)
        servers.bad = setOf("v0", "v1")
        assertEquals("v2", video.open(video.address, {}, servers::stream))
    }

    @Test
    fun `gives up after 3 other visitors`() {
        val servers = Servers(bad = List(9) { "v$it" }.toSet())
        val video = servers.youtube().video(ID)
        assertFailsWith<Refused> { video.check() }
        assertFailsWith<Refused> { video.open(video.address, {}, servers::stream) }
        assertEquals(4, servers.asked.count { it.startsWith("player") })
        assertNull(servers.visitor)
    }

    @Test
    fun `plays over HLS once 3 other visitors were refused`() {
        val servers = Servers(bad = List(9) { "v$it" }.toSet())
        val youtube = servers.youtube()
        val direct = youtube.video(ID)
        val waiting = youtube.video(ID)
        assertFalse(direct.overHls)
        assertFailsWith<Refused> { direct.check() }
        val asked = servers.asked.size
        val video = youtube.video(ID)
        assertTrue(video.overHls)
        video.check()
        assertEquals(asked + 1, servers.asked.size)
        assertFailsWith<Refused> { waiting.open(waiting.address, {}, servers::stream) }
        assertEquals(asked + 2, servers.asked.size)
        assertFailsWith<Refused> { video.open(video.address, {}, servers::stream) }
    }

    @Test
    fun `old addresses do not cost a good visitor`() {
        val servers = Servers(kept = "v0")
        val video = servers.youtube().video(ID)
        var old = true
        val answer = video.open(video.address, {}) { url ->
            if (old && "n=1&" in url) throw Refused("403", 403)
            old = false
            servers.stream(url)
        }
        assertEquals("v0", answer)
        assertEquals("v0", servers.visitor)
    }

    @Test
    fun `without a network no visitor is given up`() {
        val servers = Servers(kept = "v0")
        val video = servers.youtube().video(ID)
        servers.online = false
        assertFailsWith<IOException> { video.open(video.address, {}) { throw Refused("403", 403) } }
        assertFailsWith<IOException> { servers.youtube().video(ID) }
        assertEquals("v0", servers.visitor)

        servers.visitor = null
        servers.online = true
        val youtube = servers.youtube()
        val unchecked = youtube.video(ID)
        servers.online = false
        assertFailsWith<IOException> { unchecked.check() }
        assertEquals("v1", youtube.visitor())
    }

    @Test
    fun `a refusal counts even if an unreachable server fails first`() {
        val servers = Servers(bad = setOf("v1"))
        servers.down = OTHER
        val unreachable = CompletableFuture<Thread>()
        val video = servers.youtube().video(ID)
        val answer = video.open(video.address, {}) { url ->
            if (URI(url).host == OTHER) {
                unreachable.complete(Thread.currentThread())
                throw IOException()
            }
            unreachable.get().join()
            servers.stream(url)
        }
        assertEquals("v2", answer)
    }

    @Test
    fun `a short video proves nothing`() {
        val servers = Servers(seconds = 50)
        servers.youtube().video(ID).check()
        assertNull(servers.visitor)
        assertEquals(listOf("player v1"), servers.asked)
    }

    @Test
    fun `a kept visitor that gets no video is given up`() {
        for (refusal in listOf(400 to "", 200 to """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you’re not a bot"}}""")) {
            val servers = Servers(kept = "v0")
            servers.refusal = refusal
            val youtube = servers.youtube()
            assertFailsWith<Exception> { youtube.video(ID) }
            assertNull(servers.visitor)
            servers.refusal = null
            assertEquals("v1", youtube.visitor())
        }
        val servers = Servers(kept = "v0")
        servers.refusal = 503 to ""
        assertFailsWith<Refused> { servers.youtube().video(ID) }
        assertEquals("v0", servers.visitor)
    }

    /** YouTube, which serves [bad] visitors only the beginning. A new one is called v1, v2 and so on. */
    private class Servers(kept: String? = null, @Volatile var bad: Set<String> = emptySet(), private val seconds: Int = 313) : Memory {
        @Volatile
        override var visitor = kept

        @Volatile
        var online = true

        @Volatile
        var down: String? = null
        var refusal: Pair<Int, String>? = null
        val asked = mutableListOf<String>()
        val reached = LinkedBlockingQueue<String>()
        private var visitors = 0
        private var answers = 0

        fun youtube() = YouTube(memory = this) { url ->
            reached += url.host + url.path
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getResponseCode() = when {
                    !online || url.host == down -> throw IOException("offline")
                    url.path.endsWith("player") -> refusal?.first ?: 200
                    url.path != "/videoplayback" -> 200
                    url.path == "/videoplayback" && "$url".substringAfter("&v=") in bad -> 403
                    else -> 206.also { check(getRequestProperty("Range") == "bytes=999-999") }
                }

                override fun getInputStream() = when {
                    url.path.endsWith("visitor_id") -> """{"responseContext":{"visitorData":"v${++visitors}"}}"""
                    url.path.endsWith("player") -> {
                        val visitor = getRequestProperty("X-Goog-Visitor-Id")
                        asked += "player $visitor"
                        refusal?.second ?: PLAYER.replace("313", "$seconds").replace("fvip=5", "fvip=5&itag=251&clen=1000&n=${++answers}&v=$visitor")
                    }
                    else -> "x"
                }.byteInputStream()
            }
        }

        /** The visitor this address belongs to, if it is served. */
        fun stream(url: String) = url.substringAfter("&v=").also { if (it in bad) throw Refused("403", 403) }
    }

    private val Video.address get() = dash.substringAfter("<BaseURL").substringAfter('>').substringBefore('<').replace("&amp;", "&")

    private fun at(host: String) = "https://$host/videoplayback?itag=251"

    private fun video() = YouTube { url ->
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getResponseCode() = 200
            override fun getInputStream() = (if (url.path.endsWith("visitor_id")) VISITOR else PLAYER).byteInputStream()
        }
    }.video(ID)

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
    fun `follows a channel that YouTube forwards once, and only on YouTube`() {
        val old = "https://www.youtube.com/@HikakinTV"
        val new = "https://www.youtube.com/hikakintv"
        val channel = """{"endpoint":{"browseEndpoint":{"browseId":"UCZf__ehlCEBPop-_sldpBUQ"}}}"""
        fun to(address: String) = """{"endpoint":{"urlEndpoint":{"url":"$address"}}}"""
        fun follow(vararg answers: Pair<String, String>): Pair<String?, Int> {
            var asked = 0
            val youtube = YouTube { url ->
                val body = ByteArrayOutputStream()
                object : HttpURLConnection(url) {
                    override fun connect() = Unit
                    override fun disconnect() = Unit
                    override fun usingProxy() = false
                    override fun getOutputStream() = body
                    override fun getResponseCode() = 200
                    override fun getInputStream() = answers.first { (address) -> "\"$address\"" in "$body" }.second.byteInputStream().also { asked++ }
                }
            }
            return youtube.channelAt(old) to asked
        }
        assertEquals("UCZf__ehlCEBPop-_sldpBUQ" to 1, follow(old to channel))
        assertEquals("UCZf__ehlCEBPop-_sldpBUQ" to 2, follow(old to to(new), new to channel))
        assertEquals(null to 2, follow(old to to(new), new to to(old)))
        assertEquals(null to 1, follow(old to to("https://example.com/hikakintv")))
    }

    @Test
    fun `asks for the country in English`() {
        val asked = mutableListOf<String>()
        var translated = false
        val youtube = YouTube(country = { "AT" }, translated = { translated }) { url ->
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
        translated = true
        assertFailsWith<IOException> { youtube.search("q") }
        assertContains(asked[1], """"hl":"en-IN","gl":"AT"""")
        assertContains(asked[2], "&hl=en&gl=AT&")
        assertContains(asked[4], """"hl":"en","gl":"AT"""")
    }

    @Test
    fun `finds the original title, also of a video that plays only on YouTube`() {
        fun title(code: Int) = YouTube { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getResponseCode() = if (url.path == "/oembed") code else 200
                override fun getInputStream() = (if (url.path == "/oembed") """{"title":"Short answer"}""" else PLAYER).byteInputStream()
            }
        }.title(ID)
        assertEquals(listOf("Short answer", "T", null), listOf(200, 401, 404).map(::title))
        assertFailsWith<Refused> { title(429) }
    }

    @Test
    fun `a known original title goes before the one of a list`() {
        val item = """{"lockupViewModel":{"contentId":"%s","contentType":"LOCKUP_CONTENT_TYPE_VIDEO","metadata":{"lockupMetadataViewModel":{"title":{"content":"Translated"}}}}}"""
        val answer = """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[${item.format("a")},${item.format("b")}]}}]}"""
        val youtube = YouTube(original = { "Original".takeIf { _ -> it == "a" } }) { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getResponseCode() = 200
                override fun getInputStream() = answer.byteInputStream()
            }
        }
        assertEquals(listOf("Original", "Translated"), youtube.moreRelated("token").items.map { it.title })
    }

    private companion object {
        const val ID = "aqz-KE-bpKQ"
        const val ASSIGNED = "rr2---sn-a.googlevideo.com"
        const val OTHER = "rr5---sn-b.googlevideo.com"
        const val VISITOR = """{"responseContext":{"visitorData":"v"}}"""
        const val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"313"},
            "streamingData":{"hlsManifestUrl":"https://manifest.googlevideo.com/a.m3u8","adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5"}]}}"""
    }
}
