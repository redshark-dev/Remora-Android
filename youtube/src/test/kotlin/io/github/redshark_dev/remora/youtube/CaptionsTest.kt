package io.github.redshark_dev.remora.youtube

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CaptionsTest {
    @Test
    fun `the tracks tell the language of the video`() {
        val german = track("German (Germany)", ".de-DE", "de-DE")
        val english = track("English", ".en", "en")
        val automatic = track("English (auto-generated)", "a.en", "en", ""","kind":"asr"""")
        val cases = listOf(
            tracks(german, english, automatic) to "en",
            tracks(german, english, audio = """{"captionTrackIndices":[0,1],"defaultCaptionTrackIndex":1}""") to "en",
            tracks(german, english, audio = """{"captionTrackIndices":[0,1]}""") to null,
            tracks(german) to null,
        )
        for ((answer, language) in cases) assertEquals(language, tracksIn(answer).language, answer)
        assertEquals(
            listOf(".de-DE German (Germany) de-DE false", ".en English en false", "a.en English en true"),
            tracksIn(cases[0].first).tracks.map { "${it.id} ${it.name} ${it.language} ${it.automatic}" },
        )
    }

    @Test
    fun `automatic lines overlap and the breaks between them do not count`() {
        val answer = """{"wireMagic":"pb3","events":[
            {"tStartMs":0,"dDurationMs":1107920,"id":1,"wpWinPosId":1,"wsWinStyleId":1},
            {"tStartMs":4280,"dDurationMs":4080,"wWinId":1,"segs":[{"utf8":"This"},{"utf8":" is","tOffsetMs":480},{"utf8":" a","tOffsetMs":680},{"utf8":" three.","tOffsetMs":720}]},
            {"tStartMs":6830,"dDurationMs":1530,"wWinId":1,"aAppend":1,"segs":[{"utf8":"\n"}]},
            {"tStartMs":6840,"dDurationMs":4400,"wWinId":1,"segs":[{"utf8":"and"},{"utf8":" rendered","tOffsetMs":200}]}]}"""
        assertEquals(listOf(Line(4280, 8360, "This is a three.", words(0 to 4280, 4 to 4760, 7 to 4960, 9 to 5000)), Line(6840, 11240, "and rendered", words(0 to 6840, 3 to 7040))), linesIn(answer))
    }

    @Test
    fun `written lines keep their breaks`() =
        assertEquals(listOf(Line(1200, 3360, "in front of the\nelephants")), linesIn("""{"events":[{"tStartMs":1200,"dDurationMs":2160,"segs":[{"utf8":"in front of the\nelephants\n"}]},{"tStartMs":4000}]}"""))

    @Test
    fun `an old address is asked for anew once, a throttled one not at all`() {
        val asked = mutableListOf<String>()
        fun youtube(served: String, refusal: Int = 404) = YouTube { url ->
            if (url.path == "/api/timedtext") asked += url.query
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getResponseCode() = if (url.path != "/api/timedtext" || served in url.query) 200 else refusal
                override fun getInputStream() = when {
                    url.path.endsWith("visitor_id") -> """{"responseContext":{"visitorData":"v"}}"""
                    url.path.endsWith("player") -> PLAYER
                    else -> """{"events":[{"tStartMs":1,"dDurationMs":2,"segs":[{"utf8":"a"}]}]}"""
                }.byteInputStream()
            }
        }
        val old = Track(".en", "English", "en", false, "https://www.youtube.com/api/timedtext?expire=1")
        assertEquals(listOf(Line(1, 3, "a")), youtube(served = "expire=2").lines("aqz-KE-bpKQ", old))
        assertEquals(listOf("expire=1&fmt=json3", "expire=2&fmt=json3"), asked)
        assertFailsWith<Refused> { youtube(served = "none").lines("aqz-KE-bpKQ", old) }
        assertEquals(4, asked.size)
        assertFailsWith<Refused> { youtube(served = "none", refusal = 429).lines("aqz-KE-bpKQ", old) }
        assertEquals(5, asked.size)
    }

    private fun words(vararg words: Pair<Int, Long>) = words.map { (at, from) -> Line.Word(at, from) }

    private fun tracksIn(answer: String) = json.decodeFromString<Captions>(answer).playerCaptionsTracklistRenderer!!

    private companion object {
        fun track(name: String, id: String, language: String, more: String = "") =
            """{"baseUrl":"https://www.youtube.com/api/timedtext?expire=2","name":{"runs":[{"text":"$name"}]},"vssId":"$id","languageCode":"$language"$more}"""

        fun tracks(vararg tracks: String, audio: String = "{}") =
            """{"playerCaptionsTracklistRenderer":{"captionTracks":[${tracks.joinToString()}],"audioTracks":[$audio],"defaultAudioTrackIndex":0}}"""

        val PLAYER = """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"313"},
            "captions":${tracks(track("English", ".en", "en"))},"streamingData":{"adaptiveFormats":[{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},"url":"https://rr2---sn-a.googlevideo.com/videoplayback"}]}}"""
    }
}
