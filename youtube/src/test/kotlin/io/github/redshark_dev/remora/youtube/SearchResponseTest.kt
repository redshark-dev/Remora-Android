package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchResponseTest {
    @Test
    fun `reads videos and live streams and skips the rest`() {
        val page = searchPageIn(
            """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
            {"compactVideoRenderer":{"videoId":"aqz-KE-bpKQ","title":{"runs":[{"text":"Big Buck "},{"text":"Bunny"}]},
              "shortBylineText":{"runs":[{"text":"Blender"}]},"publishedTimeText":{"runs":[{"text":"12 years ago"}]},
              "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/small.jpg","width":320,"height":180},
                {"url":"https://i.ytimg.com/large.jpg","width":1280,"height":720}]},
              "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"10:35"}]},"style":"DEFAULT"}}]}},
            {"compactChannelRenderer":{"channelId":"c"}},
            {"compactVideoRenderer":{"videoId":"rFZHOHl-L8A","title":{"runs":[{"text":"lofi"}]},
              "thumbnailOverlays":[{"thumbnailOverlayNowPlayingRenderer":{}},
                {"thumbnailOverlayTimeStatusRenderer":{"text":{"runs":[{"text":"LIVE"}]},"style":"LIVE"}}]}}],
            "continuations":[{"nextContinuationData":{"continuation":"token"}}]}}],
            "continuations":[{"reloadContinuationData":{"continuation":"reload"}}]}}}""",
        )
        assertEquals("token", page.next)
        assertEquals(
            listOf(
                listOf("aqz-KE-bpKQ", "Big Buck Bunny", "Blender", "12 years ago", "10:35", "https://i.ytimg.com/large.jpg"),
                listOf("rFZHOHl-L8A", "lofi", null, null, "LIVE", null),
            ),
            page.videos.map { listOf(it.id, it.title, it.channel, it.age, it.length, it.thumbnail) },
        )
    }

    @Test
    fun `reads suggestions`() = assertEquals(
        listOf("schön", "schöner tag"),
        suggestionsIn("""["schö",["schön","schöner tag"],[],{"google:suggestsubtypes":[[22,30],[22,30]]}]"""),
    )
}
