package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchResponseTest {
    @Test
    fun `reads videos and live streams and skips the rest`() {
        val page = searchPageIn(
            """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
            {"compactVideoRenderer":{"videoId":"aqz-KE-bpKQ","title":{"runs":[{"text":"Big Buck "},{"text":"Bunny"}]},
              "shortBylineText":{"runs":[{"text":"Blender","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1"}}}]},"publishedTimeText":{"runs":[{"text":"Streamed 12 years ago"}]},"shortViewCountText":{"runs":[{"text":"2.4 crore views"}]},"viewCountText":{"runs":[{"text":"2,41,16,881 views"}]},
              "channelThumbnail":{"thumbnails":[{"url":"https://yt3.ggpht.com/a=s68","width":68}]},
              "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/small.jpg","width":320,"height":180},
                {"url":"https://i.ytimg.com/large.jpg","width":1280,"height":720}]},
              "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"10:35"}]},"style":"DEFAULT"}}]}},
            {"compactChannelRenderer":{"channelId":"c"}},
            {"compactVideoRenderer":{"videoId":"rFZHOHl-L8A","title":{"runs":[{"text":"lofi"}]},"viewCountText":{"runs":[{"text":"5,712"},{"text":" watching"}]},
              "thumbnailOverlays":[{"thumbnailOverlayNowPlayingRenderer":{}},
                {"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"Live now"}]},"style":"LIVE"}}]}},
            {"compactVideoRenderer":{"videoId":"JFRYeMg5rEY","title":{"runs":[{"text":"Premiere"}]},"shortViewCountText":{"runs":[{"text":"1"},{"text":" waiting"}]},
              "upcomingEventData":{"startTime":"1798747200","isReminderSet":false},
              "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"Upcoming"}]},"style":"UPCOMING"}}]}}],
            "continuations":[{"nextContinuationData":{"continuation":"token"}}]}}],
            "continuations":[{"reloadContinuationData":{"continuation":"reload"}}]}}}""",
        )
        assertEquals("token", page.next)
        assertEquals(
            listOf(
                listOf("aqz-KE-bpKQ", "Big Buck Bunny", "Blender", "24M views", "12 years", "10:35", "https://i.ytimg.com/large.jpg", "https://yt3.ggpht.com/a=s68", "UC1"),
                listOf("rFZHOHl-L8A", "lofi", null, "5.7K watching", null, "Live", null, null, null),
                listOf("JFRYeMg5rEY", "Premiere", null, "1 waiting", null, "Upcoming", null, null, null),
            ),
            page.items.map { listOf(it.id, it.title, it.channel, it.views, it.age, it.length, it.thumbnail, it.picture, it.channelId) },
        )
        assertEquals(listOf(null, null, 1_798_747_200_000), page.items.map { it.start })
    }

    @Test
    fun `reads suggestions`() = assertEquals(
        listOf("schön", "schöner tag"),
        suggestionsIn("""["schö",["schön","schöner tag"],[],{"google:suggestsubtypes":[[22,30],[22,30]]}]"""),
    )
}
