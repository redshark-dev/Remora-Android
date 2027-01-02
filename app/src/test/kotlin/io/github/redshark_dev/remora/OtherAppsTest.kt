package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.xml.sax.SAXException

/** The files have the shape the apps write, with invented names. */
class OtherAppsTest {
    private val a = "UC" + "a".repeat(22)
    private val b = "UC" + "b".repeat(22)

    private fun read(json: String) = jsonIn(json.byteInputStream(), NOW)

    private fun Stock.listed() = lists.associate { list -> list.name to kept.filter { it.list == list.id }.sortedBy(Kept::position).map(Kept::video) }

    @Test
    fun `reads Invidious, which knows IDs only`() {
        val (title, stock) = read(
            """{"subscriptions":["$a","$b","$a"],"watch_history":["video-aaaaa","video-bbbbb","broken"],"preferences":{"locale":"en-US"},
                "playlists":[{"title":"Road","description":"","privacy":"Private","videos":["video-ccccc","video-aaaaa"]},{"title":"Road","description":"","privacy":"Public","videos":["video-aaaaa","video-ddddd"]}]}""",
        )
        assertEquals(R.string.import_from_invidious, title)
        assertEquals(listOf(a to "", b to ""), stock.subscriptions.map { it.channel to it.name })
        assertEquals(listOf("video-bbbbb", "video-aaaaa"), stock.history.sortedByDescending(Opening::opened).map(Opening::video))
        assertEquals(mapOf("Road" to listOf("video-ccccc", "video-aaaaa", "video-ddddd")), stock.listed())
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads the playlists of Piped`() {
        val (title, stock) = read(
            """{"format":"Piped","version":1,"playlists":[{"name":"Road","type":"playlist","visibility":"private","videos":["https://youtube.com/watch?v=video-bbbbb","https://youtube.com/watch?v=video-aaaaa"]},
                {"name":"Empty","type":"playlist","visibility":"private","videos":["https://youtube.comundefined"]}]}""",
        )
        assertEquals(R.string.import_from_piped, title)
        assertEquals(mapOf("Road" to listOf("video-bbbbb", "video-aaaaa")), stock.listed())
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads the history of Piped, also without the fields that were left out`() {
        val (_, stock) = read(
            """{"format":"Piped","version":1,"watchHistory":[
                {"videoId":"video-aaaaa","title":"Tea","uploaderName":"Anna","uploaderUrl":"/channel/$a","duration":600,"thumbnail":"https://proxy.example/a","watchedAt":1780000000123,"currentTime":240.5},
                {"videoId":"video-bbbbb","title":"Walk","uploaderName":"Anna","uploaderUrl":"/channel/$a","duration":100,"watchedAt":1780000001000,"currentTime":95},
                {"videoId":"video-ccccc"},{"videoId":"broken"}]}""",
        )
        assertEquals(
            listOf(
                Opening("piped:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), null, 1_780_000_000_123, 240_500),
                Opening("piped:video-bbbbb:1780000001", "video-bbbbb", "Walk", a, "Anna", 100, picture("video-bbbbb"), null, 1_780_000_001_000, 95_000, watched = true),
                Opening("piped:video-ccccc:0", "video-ccccc", "", "", "", 0, picture("video-ccccc"), null, 1),
            ),
            stock.history,
        )
    }

    @Test
    fun `reads LibreTube, which leaves out what matches a default`() {
        val (title, stock) = read(
            """{"watchHistory":[{"videoId":"video-aaaaa","title":"Tea","uploadDate":"2025-03-01","uploader":"Anna","uploaderUrl":"$a","duration":600},
                {"videoId":"video-bbbbb","title":"Walk","uploader":"Anna","uploaderUrl":"$a","duration":30,"isShort":true},{"videoId":"broken"}],
                "watchPositions":[{"videoId":"video-aaaaa","position":240000},{"videoId":"video-bbbbb","position":29000}],
                "subscriptions":[{"channelId":"$a","url":"https://www.youtube.com/channel/$a","name":"Anna","avatar":"https://picture/a"},{"channelId":"$b"}],
                "localPlaylists":[{"playlist":{"id":3,"name":"Road"},"videos":[{"id":1,"playlistId":3,"videoId":"video-bbbbb","title":"Walk","uploader":"Anna","uploaderUrl":"/channel/$a","duration":30},{"id":2,"playlistId":3,"videoId":"video-aaaaa"}]}],
                "playlists":[{"name":"Road","videos":["https://www.youtube.com/watch?v=video-bbbbb"]}],
                "playlistBookmarks":[{"playlistId":"PLcourse","playlistName":"Course","uploader":"Anna","videos":15}]}""",
        )
        assertEquals(R.string.import_from_libretube, title)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a"), Triple(b, "", null)), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(
            listOf(
                Opening("libretube:video-aaaaa:0", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), 1_740_787_200_000, 1, 240_000),
                Opening("libretube:video-bbbbb:0", "video-bbbbb", "Walk", a, "Anna", 30, picture("video-bbbbb"), null, 2, 29_000, watched = true, short = true),
            ),
            stock.history,
        )
        assertEquals(mapOf("Road" to listOf("video-bbbbb", "video-aaaaa")), stock.listed())
        assertEquals(listOf("Walk" to a, "" to null), stock.kept.map { it.title to it.channelId })
        assertEquals(listOf(Triple("PLcourse", "Anna", "15 videos")), stock.playlists.map { Triple(it.id, it.channel, it.count) })
        assertEquals(Stock(), stock.newTo(stock))
        for (old in listOf("""{"localSubscriptions":[{"channelId":"$a"}]}""", """{"subscriptions":[{"channelId":"$a"}]}""")) assertEquals(listOf(a), read(old).second.subscriptions.map(Subscription::channel))
        assertEquals(mapOf("Road" to listOf("video-bbbbb")), read("""{"playlists":[{"name":"Road","videos":["https://www.youtube.com/watch?v=video-bbbbb"]}]}""").second.listed())
    }

    @Test
    fun `reads the 3 files of FreeTube, which hold an object per line`() {
        val (title, people) = read("""{"_id":"allChannels","name":"All Channels","bgColor":"#000000","subscriptions":[{"id":"$a","name":"Anna","thumbnail":"https://picture/a"}]}
            {"_id":"tea","name":"Tea","subscriptions":[{"id":"$a","name":"Anna","thumbnail":"https://picture/a"},{"id":"$b","name":"Ben","thumbnail":null}]}
        """)
        assertEquals(R.string.import_from_freetube, title)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a"), Triple(b, "Ben", null)), people.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(
            listOf(Opening("freetube:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), 5000, 1_780_000_000_123, 240_000)),
            read("""{"videoId":"video-aaaaa","title":"Tea","author":"Anna","authorId":"$a","published":5000,"description":"","viewCount":7,"lengthSeconds":600,"watchProgress":240.5,"timeWatched":1780000000123,"isLive":false,"type":"video","_id":"x"}
                """).second.history,
        )
        val playlists = listOf(
            """{"playlistName":"Road","protected":false,"videos":[{"videoId":"video-bbbbb","title":"Walk","author":"Anna","authorId":"$a","lengthSeconds":100,"timeAdded":1780000000000,"playlistItemId":"1","type":"video"}],"_id":"ft-playlist--1"}""",
            """{"playlistName":"Watch Later","protected":true,"videos":[{"videoId":"video-aaaaa","title":"Tea","lengthSeconds":"600"}],"_id":"watchLater"}""",
        )
        for (file in listOf(playlists.joinToString("\n"), playlists.toString())) {
            val stock = read(file).second
            assertEquals(mapOf("Road" to listOf("video-bbbbb")), stock.listed())
            assertEquals(listOf(Triple("freetube:Road", "Walk", 1_780_000_000_000), Triple(Shelf.Saved.name, "Tea", NOW)), stock.kept.map { Triple(it.list, it.title, it.since) })
            assertEquals(Stock(), stock.newTo(stock))
        }
    }

    @Test
    fun `reads the backup of Flow without its music`() {
        val (title, stock) = read(
            """{"version":2,"viewHistory":[{"videoId":"video-aaaaa","position":240000,"duration":600000,"timestamp":1780000000123,"title":"Tea","channelName":"Anna","channelId":"$a","isMusic":false,"isShort":true},
                {"videoId":"video-bbbbb","position":1,"duration":2,"timestamp":1780000000000,"title":"Song","isMusic":true},{"videoId":"video-ccccc","position":1,"duration":2,"timestamp":1780000000000,"title":"File","isMusic":false,"isLocal":true}],
                "subscriptions":[{"channelId":"$a","channelName":"Anna","channelThumbnail":"https://picture/a"},{"channelId":"$b","channelName":"Band","isMusic":true}],
                "playlists":[{"id":"1","name":"Road","isMusic":false,"isUserCreated":true},{"id":"2","name":"Songs","isMusic":true,"isUserCreated":true},{"id":"watch_later","name":"Watch Later","isMusic":false,"isUserCreated":true},{"id":"PLcourse","name":"Course","thumbnailUrl":"https://picture/c","isMusic":false,"isUserCreated":false}],
                "playlistVideos":[{"playlistId":"1","videoId":"video-aaaaa","position":1,"addedAt":1780000000000},{"playlistId":"1","videoId":"video-ddddd","position":0,"addedAt":1780000000000},{"playlistId":"2","videoId":"video-bbbbb","position":0,"addedAt":5},{"playlistId":"watch_later","videoId":"video-ddddd","position":0,"addedAt":1780000000000},{"playlistId":"PLcourse","videoId":"video-ddddd","position":0,"addedAt":5}],
                "videos":[{"id":"video-aaaaa","title":"Tea","channelName":"Anna","channelId":"$a","duration":600}],
                "likedVideos":[{"videoId":"video-eeeee","title":"Cake","channelName":"Anna","likedAt":1780000000000},{"videoId":"video-bbbbb","title":"Song","channelName":"Band","likedAt":5,"isMusic":true}]}""",
        )
        assertEquals(R.string.import_from_flow, title)
        assertEquals(listOf(a), stock.subscriptions.map(Subscription::channel))
        assertEquals(listOf(Opening("flow:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), null, 1_780_000_000_123, 240_000, short = true)), stock.history)
        assertEquals(mapOf("Road" to listOf("video-ddddd", "video-aaaaa")), stock.listed())
        assertEquals(listOf("flow:Road" to "", "flow:Road" to "Tea", Shelf.Saved.name to "", Shelf.Liked.name to "Cake"), stock.kept.map { it.list to it.title })
        assertEquals(listOf("PLcourse" to "1 video"), stock.playlists.map { it.id to it.count })
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads a playlist of Flow`() {
        fun playlist(about: String) = read("""{"format":"flow-playlist","version":1,"exportedAt":1780000000000,"playlist":{"name":"Road"$about},"videos":[{"id":"video-aaaaa","title":"Tea","channelName":"Anna","channelId":"$a","durationSeconds":600,"publishedAt":5000,"addedAt":1780000000000},{"id":"video-bbbbb"}]}""").second
        assertEquals(mapOf("Road" to listOf("video-aaaaa", "video-bbbbb")), playlist("").listed())
        assertEquals(listOf(5000L to 1_780_000_000_000, null to NOW), playlist("").kept.map { it.published to it.since })
        for ((kind, shelf) in listOf("watch_later" to Shelf.Saved, "liked" to Shelf.Liked)) assertEquals(listOf(shelf.name, shelf.name), playlist(""","kind":"$kind"""").kept.map(Kept::list))
        for (music in listOf(""","isMusic":true""", ""","kind":"liked_music"""")) assertEquals(Stock(), playlist(music))
    }

    @Test
    fun `reads the subscriptions of Yattee on YouTube`() {
        val (title, stock) = read(
            """[{"channelID":"$a","name":"Anna","avatarURLString":"https://picture/a","subscribedAt":"2026-01-02T03:04:05Z"},
                {"channelID":"ben@video.example","name":"Ben","subscribedAt":"2026-01-02T03:04:05Z"}]""",
        )
        assertEquals(R.string.import_from_yattee, title)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a")), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
    }

    @Test
    fun `reads Stream Tube, which numbers the lists it has by itself`() {
        fun video(id: String, title: String) = """{"id":"$id","title":"$title","channelName":"Anna","channelUrl":"https://www.youtube.com/channel/$a","thumbnail":null,"durationSec":600}"""
        val (title, stock) = read(
            """{"streamtube_backup":1,"subscriptions":[{"url":"https://www.youtube.com/channel/$a","id":"$a","name":"Anna","avatar":"https://picture/a","at":5}],
                "history":[{"video":${video("video-aaaaa", "Tea")},"watchedAt":1780000000123,"positionMs":240000,"isShort":true}],
                "playlists":[{"id":1,"name":"Liked","system":1,"videos":[${video("video-aaaaa", "Tea")}]},{"id":2,"name":"Watch later","system":2,"videos":[${video("video-bbbbb", "Walk")}]},{"id":7,"name":"Road","videos":[${video("video-ccccc", "Cake")}]}],
                "saved":[{"url":"https://www.youtube.com/playlist?list=PLcourse","name":"Course","thumbnail":null,"uploader":"Anna","count":-1}],"settings":{}}""",
        )
        assertEquals(R.string.import_from_streamtube, title)
        assertEquals(listOf(a), stock.subscriptions.map(Subscription::channel))
        assertEquals(listOf(Opening("streamtube:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), null, 1_780_000_000_123, 240_000, short = true)), stock.history)
        assertEquals(listOf("streamtube:Road" to "Cake", Shelf.Liked.name to "Tea", Shelf.Saved.name to "Walk"), stock.kept.map { it.list to it.title })
        assertEquals(listOf(Triple("PLcourse", "Anna", null)), stock.playlists.map { Triple(it.id, it.channel, it.count) })
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads TubeHaus, which counts in seconds`() {
        fun video(id: String, title: String) = """{"id":"$id","title":"$title","author":"Anna","authorId":"$a","len":600,"published":5,"views":7"""
        val (title, stock) = read(
            """{"format":"tubehaus-backup","version":1,"exported":1780000000,"subs":{"$a":{"name":"Anna","thumb":"https://picture/a"}},"hist":[${video("video-aaaaa", "Tea")},"at":1780000000}],
                "pos":{"video-aaaaa":[240,600,1780000000]},"wl":[${video("video-bbbbb", "Walk")}}],"likes":[${video("video-aaaaa", "Tea")}}],"dislikes":["video-ccccc"],
                "playlists":{"HP1":{"title":"Road","items":[${video("video-ddddd", "Cake")}}]},"HP2":{"title":"Songs","music":true,"items":[${video("video-eeeee", "Song")}}]}},"groups":[],"hidden":[],"shorts":{}}""",
        )
        assertEquals(R.string.import_from_tubehaus, title)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a")), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(listOf(Opening("tubehaus:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), 5000, 1_780_000_000_000, 240_000)), stock.history)
        assertEquals(listOf("tubehaus:Road" to "Cake", Shelf.Saved.name to "Walk", Shelf.Liked.name to "Tea", Shelf.Disliked.name to ""), stock.kept.map { it.list to it.title })
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads the channels of an OPML file`() {
        fun read(opml: String) = textIn(opml.byteInputStream(), "feeds", NOW).let { (title, stock) -> title to stock.subscriptions.map { it.channel to it.name } }
        val outlines = """<opml version="1.1"><body><outline text="Videos" title="Videos">
            <outline text="Anna" title="Anna &amp; Co" type="rss" xmlUrl="https://www.youtube.com/feeds/videos.xml?channel_id=$a"/>
            <outline text="Ben" type="rss" xmlUrl="http://youtube.com/feeds/videos.xml?channel_id=$b"/>
            <outline text="Blog" type="rss" xmlUrl="https://blog.example/feed"/></outline></body></opml>"""
        for (start in listOf("", "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")) assertEquals(R.string.import_from_opml to listOf(a to "Anna & Co", b to "Ben"), read(start + outlines))
        assertFailsWith<SAXException> { read("<opml>") }
    }

    @Test
    fun `a list of links gets the name of its file`() {
        val (title, stock) = textIn(
            """
            # https://www.youtube.com/watch?v=video-zzzzz
            ; https://youtu.be/video-yyyyy
            https://www.youtube.com/watch?v=video-bbbbb&t=5 # Walk

              https://youtu.be/video-aaaaa
            https://www.youtube.com/shorts/video-ccccc
            https://youtu.be/video-bbbbb
            https://blog.example/
            """.byteInputStream(),
            "Road", NOW,
        )
        assertEquals(R.string.import_from_links, title)
        assertEquals(mapOf("Road" to listOf("video-bbbbb", "video-aaaaa", "video-ccccc")), stock.listed())
        assertEquals(Stock(), stock.newTo(stock))
        for (other in listOf("", "Nothing here", "a\u0000\nhttps://youtu.be/video-aaaaa")) assertEquals(Stock(), textIn(other.byteInputStream(), "Road", NOW).second, other)
    }
}

private const val NOW = 1_790_000_000_000L
