package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchResponseTest {
    @Test
    fun `reads videos and live streams and skips the rest`() {
        val page = searchPageIn(
            """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
            {"compactVideoRenderer":{"videoId":"aqz-KE-bpKQ","title":{"runs":[{"text":"Big Buck "},{"text":"Bunny"}]},
              "shortBylineText":{"runs":[{"text":"Blender","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1"}}}]},"publishedTimeText":{"runs":[{"text":"Streamed 12 years ago"}]},"shortViewCountText":{"runs":[{"text":"24M views"}]},
              "channelThumbnail":{"thumbnails":[{"url":"https://yt3.ggpht.com/a=s68","width":68}]},
              "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/small.jpg","width":320,"height":180},
                {"url":"https://i.ytimg.com/large.jpg","width":1280,"height":720}]},
              "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"10:35"}]},"style":"DEFAULT"}}]}},
            {"compactChannelRenderer":{"channelId":"c"}},
            {"compactVideoRenderer":{"videoId":"rFZHOHl-L8A","title":{"runs":[{"text":"lofi"}]},"shortViewCountText":{"runs":[{"text":"5.7K"},{"text":" watching"}]},
              "thumbnailOverlays":[{"thumbnailOverlayNowPlayingRenderer":{}},
                {"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"Live now"}]},"style":"LIVE"}}]}}],
            "continuations":[{"nextContinuationData":{"continuation":"token"}}]}}],
            "continuations":[{"reloadContinuationData":{"continuation":"reload"}}]}}}""",
        )
        assertEquals("token", page.next)
        assertEquals(
            listOf(
                listOf("aqz-KE-bpKQ", "Big Buck Bunny", "Blender", "24M views", "12 years", "10:35", "https://i.ytimg.com/large.jpg", "https://yt3.ggpht.com/a=s68", "UC1"),
                listOf("rFZHOHl-L8A", "lofi", null, "5.7K watching", null, "Live", null, null, null),
            ),
            page.items.map { listOf(it.id, it.title, it.channel, it.views, it.age, it.length, it.thumbnail, it.picture, it.channelId) },
        )
    }

    @Test
    fun `reads suggestions`() = assertEquals(
        listOf("schön", "schöner tag"),
        suggestionsIn("""["schö",["schön","schöner tag"],[],{"google:suggestsubtypes":[[22,30],[22,30]]}]"""),
    )
}
