package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class UploadsResponseTest {
    @Test
    fun `reads videos and Shorts of a feed`() {
        val uploads = uploadsIn(
            """<?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
             <link rel="alternate" href="https://www.youtube.com/channel/UCa"/><title>Channel</title><published>2015-03-03T23:11:55+00:00</published>
             <entry><yt:videoId>j2OwxOGwadU</yt:videoId><title>Schön &amp; gut</title>
              <link rel="alternate" href="https://www.youtube.com/watch?v=j2OwxOGwadU"/><published>1970-01-01T01:00:01+01:00</published>
              <media:group><media:title>Other</media:title></media:group></entry>
             <entry><yt:videoId>FRxrnyYaNuc</yt:videoId><title>S</title>
              <link rel="alternate" href="https://www.youtube.com/shorts/FRxrnyYaNuc"/><published>1970-01-01T00:00:02+00:00</published></entry>
            </feed>""",
        )
        assertEquals(
            listOf(listOf("j2OwxOGwadU", "Schön & gut", 1_000L, false), listOf("FRxrnyYaNuc", "S", 2_000L, true)),
            uploads.map { listOf(it.id, it.title, it.published, it.short) },
        )
    }

    @Test
    fun `reads the picture and the lengths of a channel`() {
        fun video(id: String, overlays: String) =
            """{"richItemRenderer":{"content":{"lockupViewModel":{"contentImage":{"thumbnailViewModel":{"overlays":[$overlays{}]}},"contentId":"$id"}}}}"""
        fun badge(text: String) = """{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$text"}}]}},"""
        val videos = listOf(video("a", badge("17:18")), video("b", badge("Upcoming")), video("c", "")).joinToString()
        val channel = channelIn(
            """{"metadata":{"channelMetadataRenderer":{"avatar":{"thumbnails":[{"url":"https://yt3/x=s900-c-k-no-rj","width":900}]}}},
                "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{}},
                {"tabRenderer":{"content":{"richGridRenderer":{"contents":[$videos,{}]}}}}]}}}""",
        )
        assertEquals("https://yt3/x=s176-c-k-no-rj", channel.picture)
        assertEquals(mapOf("a" to "17:18", "b" to "Upcoming"), channel.lengths)
    }
}
