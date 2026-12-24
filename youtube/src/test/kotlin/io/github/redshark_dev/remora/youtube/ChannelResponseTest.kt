package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChannelResponseTest {
    private fun video(id: String, badge: String, vararg parts: String, members: Boolean = false) =
        """{"richItemRenderer":{"content":{"lockupViewModel":{"contentId":"$id","contentImage":{"thumbnailViewModel":{
            "image":{"sources":[{"url":"small","width":360},{"url":"large","width":720}]},
            "overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$badge"}}]}},{}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"Title $id"},"metadata":{"contentMetadataViewModel":{"metadataRows":[
            {"metadataParts":[${parts.joinToString { """{"text":{"content":"$it"}}""" }}]}
            ${if (members) """,{"badges":[{"badgeViewModel":{"badgeText":"Members only"}}]}""" else ""}]}}}}}}}}"""

    private fun more(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""

    private fun chip(name: String) = """{"chipViewModel":{"text":"$name","tapCommand":{"innertubeCommand":{"continuationCommand":{"token":"to $name"}}}}}"""

    private fun page(chips: String, vararg tabs: String) = channelPageIn(
        """{"header":{"pageHeaderRenderer":{"content":{"pageHeaderViewModel":{
            "image":{"decoratedAvatarViewModel":{"avatar":{"avatarViewModel":{"image":{"sources":[{"url":"https://yt3/x=s72-c","width":72}]}}}}},
            "metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"@name"}}]},
            {"metadataParts":[{"text":{"content":"17.3M subscribers"}},{"text":{"content":"1.7K videos"}}]}]}}}}}},
            "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[${tabs.joinToString("") { """{"tabRenderer":{"title":"$it"}},""" }}
            {"tabRenderer":{"title":"Home","content":{"richGridRenderer":{"header":{"chipBarViewModel":{"chips":[$chips]}},
            "contents":[${video("a", "13:47", "83K views", "8 days ago")},${video("b", "1:00", "1 day ago", members = true)},${more("next")}]}}}},{}]}}}""",
    )

    @Test
    fun `reads the head and the videos without those for members`() {
        val page = page("", "Videos")
        assertEquals("https://yt3/x=s176-c", page.picture)
        assertEquals("17.3M subscribers", page.subscribers)
        val video = page.videos.videos.single()
        assertEquals(listOf("a", "Title a", "8 days ago", "13:47", "large"), listOf(video.id, video.title, video.age, video.length, video.thumbnail))
        assertEquals("next", page.videos.next)
    }

    @Test
    fun `offers only the orders a channel has`() {
        fun ChannelPage.offered() = orders.map { it.sort to it.token }
        val chips = listOf("Latest", "Popular", "Oldest").joinToString(transform = ::chip)
        val menu = listOf("Latest", "Popular").joinToString {
            """{"listItemViewModel":{"title":{"content":"$it"},"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":
                {"commandExecutorCommand":{"commands":[{},{"continuationCommand":{"token":"to $it"}}]}}}}}}}"""
        }
        val hidden = """{"chipViewModel":{"text":"Latest","tapCommand":{"innertubeCommand":{"showSheetCommand":{"panelLoadingStrategy":
            {"inlineContent":{"sheetViewModel":{"content":{"listViewModel":{"listItems":[$menu]}}}}}}}}}},${chip("Members only")},${chip("Public")}"""
        val latest = Sort.Latest to null
        val live = Sort.Live to null
        assertEquals(listOf(latest, Sort.Popular to "to Popular", Sort.Oldest to "to Oldest", live), page(chips, "Videos", "Live").offered())
        assertEquals(listOf(latest, Sort.Popular to "to Popular"), page(hidden, "Videos").offered())
        assertEquals(listOf(latest), page("", "Videos").offered())
        assertEquals(listOf(live), page("", "Live").offered())
        assertEquals(emptyList(), page("").offered())
    }

    @Test
    fun `reads the page that follows and the start of another order`() {
        val following = channelVideosIn("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${video("c", "LIVE", "4.6K watching")}]}}]}""")
        assertEquals(listOf("c", "4.6K watching", "LIVE", null), following.videos.single().let { listOf(it.id, it.age, it.length, following.next) })
        val other = channelVideosIn(
            """{"onResponseReceivedActions":[{"reloadContinuationItemsCommand":{"continuationItems":[{}]}},
                {"reloadContinuationItemsCommand":{"continuationItems":[${video("d", "54:42", "84K views", "Streamed 1 month ago")},${more("2")}]}}]}""",
        )
        assertEquals(listOf("d", "1 month ago", "2"), other.videos.single().let { listOf(it.id, it.age, other.next) })
    }

    @Test
    fun `an answer without a channel is an error`() {
        assertFailsWith<SerializationException> { channelPageIn("{}") }
    }
}
