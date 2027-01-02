package io.github.redshark_dev.remora.youtube

import java.util.Locale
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
    fun `tells the facts of a video that does not play, and none of one that is gone`() {
        val answer = """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"This video is unavailable"},"videoDetails":{"title":"Big \"Buck\" Bunny","lengthSeconds":"635","channelId":"UCa","author":"Blender"},""" +
            """"microformat":{"playerMicroformatRenderer":{"publishDate":"2014-11-10T06:05:55-08:00","isShortsEligible":false}}}"""
        assertEquals(Facts("Big \"Buck\" Bunny", "Blender", "UCa", 635, 1_415_628_355_000, false), factsIn(answer))
        assertEquals(null, factsIn("""{"playabilityStatus":{"status":"ERROR","reason":"This video is unavailable"}}"""))
        assertFailsWith<Refused> { factsIn("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you’re not a bot"}}""") }
    }

    @Test
    fun `offers one stream per codec and quality with its fallback server`() {
        val video = videoIn(
            response(
                """{"itag":303,"mimeType":"video/webm; codecs=\"vp9\"","width":1920,"height":960,"fps":60,"qualityLabel":"1080p60","averageBitrate":700,$STREAM}""",
                """{"itag":302,"mimeType":"video/webm; codecs=\"vp9\"","width":1280,"height":720,"fps":60,$STREAM}""",
                """{"itag":335,"mimeType":"video/webm; codecs=\"vp9.2\"","width":1920,"height":1080,"fps":60,$HDR,$STREAM}""",
                """{"itag":299,"mimeType":"video/mp4; codecs=\"avc1.64002A\"","width":1920,"height":1080,"fps":60,$STREAM}""",
                """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","audioSampleRate":"48000",$STREAM}""",
                """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","isDrc":true,$STREAM}""",
                """{"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"",$STREAM}""",
            ),
        )
        assertEquals("https://i.ytimg.com/large.jpg", video.thumbnail)
        assertEquals("UCa", video.channel)

        val mpd = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(video.dash.byteInputStream())
        val sets = mpd.elements("AdaptationSet").map { set -> set.elements("Representation").map { it.getAttribute("id") } }
        assertEquals(listOf(listOf("aqz-KE-bpKQ 303 1080", "aqz-KE-bpKQ 302 720"), listOf("aqz-KE-bpKQ 299 1080"), listOf("aqz-KE-bpKQ 251"), listOf("aqz-KE-bpKQ 140")), sets)
        assertEquals(listOf(700, 1000, 1000, 1000, 1000), sets.flatten().map(video.rates::get))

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
    fun `a copy holds one picture and one sound, in the quality or the next lower one`() {
        fun picture(itag: Int, codec: String, label: String, size: Int) =
            """{"itag":$itag,"mimeType":"video/mp4; codecs=\"$codec\"","width":1280,"height":536,"fps":30,"qualityLabel":"$label",${stream(itag, size)}}"""
        val answer = response(
            picture(248, "vp9", "1080p", 9),
            picture(398, "av01.0.05M.08", "720p", 5),
            picture(302, "vp9", "720p60", 7),
            picture(136, "avc1.4D401F", "720p", 8),
            picture(244, "vp9", "480p", 4),
            """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","audioSampleRate":"48000",${stream(251, 2)}}""",
            """{"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"",${stream(140, 3)}}""",
        )
        fun copy(quality: Int) = videoIn(answer).copy(quality, ABOUT)
        assertEquals(listOf(1080, 720, 480, 480, 0), listOf(2160, 720, 719, 144, Copy.SOUND_ONLY).map { copy(it).quality })
        assertEquals(setOf(Copy.SOUND), copy(Copy.SOUND_ONLY).files.keys)
        assertEquals(listOf(480, 720, 1080), videoIn(answer).copyQualities)

        val copy = Copy.read(copy(720).written())
        assertEquals(mapOf("picture" to Copy.Stream("itag=302 lmt=1 xtags=null", 7), "sound" to Copy.Stream("itag=251 lmt=1 xtags=null", 2)), copy.files)
        assertEquals(listOf("Intro"), copy.about.chapters.map { it.title })
        val mpd = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(YouTube().video(copy).dash.byteInputStream())
        assertEquals(listOf("aqz-KE-bpKQ 302 720" to "picture", "aqz-KE-bpKQ 251" to "sound"), mpd.elements("Representation").map { it.getAttribute("id") to it.elements("BaseURL").single().textContent })
    }

    @Test
    fun `finds the picture of a moment on the sharpest sheets`() {
        val base = "https://i.ytimg.com/sb/id/storyboard3_L\$L/\$N.jpg?sqp=x"
        val board = storyboardIn("$base|48#27#100#10#10#0#default#a|160#90#128#5#5#5000#M\$M#b")!!
        val cases = listOf(
            0L to Storyboard.Tile(0, 0, 0),
            34_999L to Storyboard.Tile(0, 160, 90),
            125_000L to Storyboard.Tile(1, 0, 0),
            900_000L to Storyboard.Tile(5, 320, 0),
        )
        for ((position, tile) in cases) assertEquals(tile, board.tile(position, 640_000), "at $position")
        assertEquals("https://i.ytimg.com/sb/id/storyboard3_L1/M5.jpg?sqp=x&sigh=b", board.sheet(5))
        assertEquals(listOf(null, null), listOf(board.sheet(-1), board.sheet(6)))
        assertEquals("https://i.ytimg.com/sb/id/storyboard3_L0/default.jpg?sqp=x&sigh=a", board.overview?.sheet(0))

        val spread = storyboardIn("$base|48#27#100#10#10#0#default#a")!!
        assertEquals(Storyboard.Tile(0, 0, 135), spread.tile(5_000, 10_000))
    }

    @Test
    fun `a storyboard it cannot read is none`() {
        for (spec in listOf("", "https://i.ytimg.com", "x|160#90#0#5#5#5000#M\$M#b", "x|160#90#a#5#5#5000#M\$M#b", "x|160#90")) {
            assertEquals(null, storyboardIn(spec), spec)
        }
    }

    @Test
    fun `passes on why YouTube refuses a video`() {
        fun refusal(reason: String) = assertFailsWith<Unplayable> { videoIn("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"$reason"}}""") }
        assertEquals("This video is private", refusal("This video is private").message)
        assertEquals(listOf(false, true), listOf("This video is private", "Sign in to confirm you’re not a bot").map { refusal(it).passing })
        assertFailsWith<Unplayable> { videoIn(response()) }
    }

    @Test
    fun `tells when a video starts that does not play yet`() {
        fun answer(slate: String) = """{"playabilityStatus":{"status":"LIVE_STREAM_OFFLINE","reason":"Premieres in 4 hours","liveStreamability":{"liveStreamabilityRenderer":{"videoId":"JFRYeMg5rEY",
            "offlineSlate":{"liveStreamOfflineSlateRenderer":{$slate"mainText":{"runs":[{"text":"Premieres in 4 hours"}]}}}}}},
            "videoDetails":{"title":"Premiere","author":"Channel","channelId":"UCa","lengthSeconds":"0","isUpcoming":true,"thumbnail":{"thumbnails":[{"url":"large","width":1280}]}}}"""
        fun refusal(slate: String) = assertFailsWith<NotStarted> { videoIn(answer(slate)) }
        val start = """"scheduledStartTime":"1798747200","""
        assertEquals(listOf("Premiere", "Channel", "UCa", "large", 1_798_747_200_000), refusal(start).run { listOf(video.title, video.author, video.channel, video.thumbnail, this.start) })
        assertEquals(null, refusal("").start)
        assertEquals(1_798_747_200_000, factsIn(answer(start))?.start)
    }

    @Test
    fun `a Short is upright or square and at most 3 min long`() {
        val cases = mapOf(
            Triple(1080, 1920, 180) to true,
            Triple(1080, 1920, 181) to false,
            Triple(1080, 1080, 180) to true,
            Triple(1080, 1080, 181) to false,
            Triple(1082, 1080, 30) to false,
            Triple(1080, 1920, 0) to false,
        )
        for ((video, short) in cases) {
            val (width, height, seconds) = video
            val answer = response("""{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"",$STREAM}""", """{"itag":303,"mimeType":"video/webm; codecs=\"vp9\"","width":$width,"height":$height,"fps":60,$STREAM}""", seconds = seconds)
            assertEquals(short, videoIn(answer).short, "$video")
        }
        assertEquals(false, videoIn(response("""{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"",$STREAM}""", seconds = 30)).short)
    }

    @Test
    fun `plays over HLS if the answer has no direct stream`() {
        val sabr = """{"itag":303,"mimeType":"video/webm; codecs=\"vp9\"","bitrate":1000,"width":1080,"height":1920,"fps":60}"""
        assertFailsWith<Unplayable> { videoIn(response(sabr)) }
        val video = videoIn(response(sabr, seconds = 30).replace("\"adaptiveFormats", HLS))
        assertEquals(true, video.overHls)
        assertEquals(true, video.short)
    }

    @Test
    fun `tells a live stream and its remains from a video`() {
        val unranged = """{"itag":137,"mimeType":"video/mp4; codecs=\"avc1\"","bitrate":1000,"width":1920,"height":1080,"fps":30,"url":"https://rr2---sn-a.googlevideo.com/videoplayback"}"""
        val ranged = """{"itag":251,"mimeType":"audio/webm; codecs=\"opus\"",$STREAM}"""
        fun stream(marks: String, format: String = unranged) =
            videoIn(response(format).replace("\"adaptiveFormats", HLS).replace("\"title", "$marks\"title")).stream?.run { live to seekable }
        assertEquals(true to true, stream(""""isLive":true,"isLiveDvrEnabled":true,"""))
        assertEquals(true to false, stream(""""isLive":true,"""))
        assertEquals(false to true, stream(""""isPostLiveDvr":true,"""))
        assertEquals(null, stream(""""isPostLiveDvr":true,""", ranged))
        assertEquals(null, stream(""))
    }

    @Test
    fun `plays the original of a dubbed video, not what YouTube marks as default`() {
        fun sound(itag: Int, id: String, name: String, size: Int, default: Boolean = false) =
            """{"itag":$itag,"mimeType":"audio/webm; codecs=\"opus\"","audioTrack":{"id":"$id","displayName":"$name","audioIsDefault":$default},${stream(itag, size)}}"""
        val answer = response(
            sound(251, "de-DE.10", "German (DE)", 9, default = true),
            sound(250, "de-DE.10", "German (DE)", 8, default = true),
            sound(251, "en-US.4", "English (US) original", 3),
            sound(250, "en-US.4", "English (US) original", 2),
        )
        fun sets(video: Video) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(video.dash.byteInputStream()).elements("AdaptationSet").map { set ->
            Triple(set.elements("Label").single().textContent, set.elements("Role").map { it.getAttribute("value") }, set.elements("Representation").map { it.getAttribute("id") })
        }
        fun german(dubbed: Boolean) = listOf(
            Triple("aqz-KE-bpKQ de-DE.10", listOf("dub").filter { !dubbed }, listOf("aqz-KE-bpKQ 251 de-DE.10", "aqz-KE-bpKQ 250 de-DE.10")),
            Triple("aqz-KE-bpKQ en-US.4", listOf("dub").filter { dubbed }, listOf("aqz-KE-bpKQ 251 en-US.4", "aqz-KE-bpKQ 250 en-US.4")),
        )
        for ((wish, dubbed, size) in listOf(Triple(null, false, 3L), Triple(Locale.GERMAN, true, 9L), Triple(Locale.FRENCH, false, 3L))) {
            val video = videoIn(answer, "aqz-KE-bpKQ", "v", YouTube(dubbed = { wish })) {}
            assertEquals(listOf("German (DE)" to false, "English (US)" to true), video.sounds.map { it.name to it.original })
            assertEquals(german(dubbed), sets(video), "$wish")
            assertEquals(size, video.copy(Copy.SOUND_ONLY, ABOUT).size, "$wish")
        }
    }

    @Test
    fun `finds the sound in the wished language, otherwise the original`() {
        val cases = listOf(
            Triple(listOf("de.3", "en-US.4"), null, "en-US.4"),
            Triple(listOf("de.3", "en-US.4"), "de-AT", "de.3"),
            Triple(listOf("de.3", "en-US.4"), "it", "en-US.4"),
            Triple(listOf("en-GB.3", "en-US.4"), "en-GB", "en-US.4"),
            Triple(listOf("pt-PT.10", "pt-BR.10", "en.4"), "pt-BR", "pt-BR.10"),
            Triple(listOf("zh-Hans.10", "zh-Hant.10", "en.4"), "zh-Hant-TW", "zh-Hant.10"),
            Triple(listOf("fr.3", "de.3"), null, "fr.3"),
            Triple(emptyList(), "de", null),
        )
        for ((ids, wish, found) in cases) assertEquals(found, ids.map { Sound(it, it) }.usual(wish?.let(Locale::forLanguageTag))?.id, "$ids $wish")
        assertEquals("de.3", listOf(Sound("fr.3", "French"), Sound("de.3", "German", default = true)).usual(null)?.id)
    }

    @Test
    fun `HLS leaves out HDR and names each sound by its ID`() {
        fun sound(name: String, id: String) = """#EXT-X-MEDIA:URI="$id",TYPE=AUDIO,GROUP-ID="234",NAME="$name",YT-EXT-AUDIO-CONTENT-ID="$id",DEFAULT=NO"""
        fun picture(range: String) = "#EXT-X-STREAM-INF:BANDWIDTH=1,VIDEO-RANGE=$range,AUDIO=\"234\"\nhttps://$range"
        fun playlist(vararg parts: String) = (listOf("#EXTM3U") + parts).joinToString("\n")
        assertEquals(
            playlist(sound("de.3", "de.3"), sound("en-US.4", "en-US.4"), picture("SDR")),
            playable(playlist(sound("German", "de.3"), sound("English (US) original", "en-US.4"), picture("PQ"), picture("SDR"), picture("HLG"))),
        )
        val plain = playlist("""#EXT-X-MEDIA:URI="a",TYPE=AUDIO,GROUP-ID="234",NAME="Default",DEFAULT=YES""", picture("SDR"))
        assertEquals(plain, playable(plain))
    }

    private fun videoIn(response: String) = videoIn(response, "aqz-KE-bpKQ", "v", YouTube()) {}

    private fun response(vararg formats: String, seconds: Int = 313) =
        """{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"T","author":"A","channelId":"UCa","lengthSeconds":"$seconds","thumbnail":{"thumbnails":[
            {"url":"https://i.ytimg.com/small.jpg","width":320},{"url":"https://i.ytimg.com/large.jpg","width":1280}]}},
            "streamingData":{"adaptiveFormats":[${formats.joinToString()}]}}"""

    private fun org.w3c.dom.Node.elements(tag: String): List<Element> {
        val nodes = if (this is Element) getElementsByTagName(tag) else (this as org.w3c.dom.Document).getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun stream(itag: Int, size: Int) = """"bitrate":1000,"initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
        "url":"https://rr2---sn-a.googlevideo.com/videoplayback?itag=$itag&lmt=1&clen=$size&mn=sn-a%2Csn-b&fvip=5""""

    private companion object {
        val ABOUT = About(null, null, null, null, null, listOf(Passage("Hello", second = 3)), listOf(Chapter(0, "Intro")))
        const val HLS = "\"hlsManifestUrl\":\"https://manifest.googlevideo.com/a.m3u8\",\"adaptiveFormats"
        const val STREAM = """"bitrate":1000,"initRange":{"start":"0","end":"228"},"indexRange":{"start":"229","end":"1334"},
            "url":"https://rr2---sn-a.googlevideo.com/videoplayback?mn=sn-a%2Csn-b&fvip=5""""
        const val HDR = """"colorInfo":{"transferCharacteristics":"COLOR_TRANSFER_CHARACTERISTICS_SMPTEST2084"}"""
    }
}
