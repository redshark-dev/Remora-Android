package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class LinkTest {
    @Test
    fun `tells what a link leads to`() {
        val id = "UCSMOQeBJ2RAnuFungnQOxLg"
        mapOf(
            "https://music.youtube.com/watch?v=aqz-KE-bpKQ&list=PL1" to Link.Video("aqz-KE-bpKQ", null),
            "https://piped.video/shorts/aqz-KE-bpKQ" to Link.Video("aqz-KE-bpKQ", null),
            "https://pipe.example/watch?v=aqz-KE-bpKQ&t=90" to Link.Video("aqz-KE-bpKQ", 90_000),
            "https://www.youtube.com/playlist?si=a&list=PL-1_a" to Link.Playlist("PL-1_a"),
            "https://music.youtube.com/playlist?list=OLAK5uy_a&feature=share" to Link.Playlist("OLAK5uy_a"),
            "Look: https://pipe.example/playlist?list=PL1." to Link.Playlist("PL1"),
            "http://youtube.com/post/Ugkx-a_1?si=b" to Link.Post("Ugkx-a_1"),
            "https://www.youtube.com/channel/$id/community?lb=Ugkx1" to Link.Post("Ugkx1"),
            "https://pipe.example/channel/$id" to Link.Channel("https://www.youtube.com/channel/$id"),
            "https://music.youtube.com/channel/$id?si=a" to Link.Channel("https://www.youtube.com/channel/$id?si=a"),
            "My channel (https://m.youtube.com/@name/videos), look" to Link.Channel("https://www.youtube.com/@name/videos"),
            "https://piped.kavin.rocks/c/name" to Link.Channel("https://www.youtube.com/c/name"),
            "https://YouTube.com/name" to Link.Channel("https://www.youtube.com/name"),
            "https://social.example/@name" to Link.Other("https://social.example/@name"),
            "https://social.example/post/1" to Link.Other("https://social.example/post/1"),
            "https://notyoutube.com/@name" to Link.Other("https://notyoutube.com/@name"),
            "https://youtube.com/clip/Ugkx1?si=a" to Link.Other("https://www.youtube.com/clip/Ugkx1?si=a"),
            "https://www.youtube.com/" to Link.Other("https://www.youtube.com/"),
            "https://www.youtube.com" to Link.Other("https://www.youtube.com"),
            "hello world" to null,
        ).forEach { (text, link) -> assertEquals(link, linkIn(text), text) }
    }

    @Test
    fun `reads the time in a link`() {
        mapOf(
            "t=90" to 90_000L,
            "t=90s" to 90_000L,
            "start=5" to 5_000L,
            "t=1h2m3s" to 3_723_000L,
            "t=2m" to 120_000L,
            "t=0" to 0L,
            "t=" to null,
            "t=soon" to null,
            "t=99999999999999999999" to null,
            "at=5" to null,
        ).forEach { (time, place) ->
            assertEquals(Link.Video("aqz-KE-bpKQ", place), linkIn("https://youtu.be/aqz-KE-bpKQ?si=a&$time"), time)
        }
        assertEquals(Link.Video("aqz-KE-bpKQ", 7_000), linkIn("Look https://www.youtube.com/watch?t=7&v=aqz-KE-bpKQ. ?t=9"))
        assertEquals(Link.Video("aqz-KE-bpKQ", 7_000), linkIn("https://youtu.be/aqz-KE-bpKQ#t=7"))
    }
}
