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
              <media:group><media:title>Other</media:title><media:community><media:statistics views="20715"/></media:community></media:group></entry>
             <entry><yt:videoId>FRxrnyYaNuc</yt:videoId><title>S</title>
              <link rel="alternate" href="https://www.youtube.com/shorts/FRxrnyYaNuc"/><published>1970-01-01T00:00:02+00:00</published></entry>
            </feed>""",
        )
        assertEquals(
            listOf(listOf("j2OwxOGwadU", "Schön & gut", 1_000L, false, 20_715L), listOf("FRxrnyYaNuc", "S", 2_000L, true, null)),
            uploads.map { listOf(it.id, it.title, it.published, it.short, it.views) },
        )
    }

    @Test
    fun `reads the name, the picture and the lengths of a channel`() {
        fun video(id: String, overlays: String, views: String = "83K views") =
            """{"richItemRenderer":{"content":{"lockupViewModel":{"contentImage":{"thumbnailViewModel":{"overlays":[$overlays{}]}},"contentId":"$id","metadata":{"parts":[{"text":{"content":"8 days ago"}},{"text":{"content":"$views"}}]}}}}}"""
        fun badge(text: String) = """{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$text"}}]}},"""
        val videos = listOf(video("a", badge("17:18")), video("b", badge("Upcoming")), video("c", ""), video("d", badge("LIVE"), "5.7K watching"), video("e", badge("Upcoming"), "Premieres 12/31/26, 8:00\u202fPM")).joinToString()
        val channel = channelIn(
            """{"metadata":{"channelMetadataRenderer":{"avatar":{"thumbnails":[{"url":"https://yt3/x=s900-c-k-no-rj","width":900}]},"title":"Anna"}},
                "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{}},
                {"tabRenderer":{"content":{"richGridRenderer":{"contents":[$videos,{}]}}}}]}}}""",
        )
        assertEquals("Anna" to "https://yt3/x=s176-c-k-no-rj", channel.name to channel.picture)
        assertEquals(mapOf("a" to "17:18", "b" to "Upcoming", "d" to "Live", "e" to "Upcoming"), channel.lengths)
        assertEquals(mapOf("a" to "83K views", "b" to "83K views", "c" to "83K views", "d" to "5.7K watching"), channel.views)
        assertEquals(mapOf("e" to 1_798_747_200_000), channel.starts)
    }
}
