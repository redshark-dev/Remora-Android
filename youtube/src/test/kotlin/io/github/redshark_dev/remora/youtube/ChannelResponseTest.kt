package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChannelResponseTest {
    private fun video(id: String, badge: String, vararg parts: String, members: Boolean = false, channel: String? = null) =
        """{"richItemRenderer":{"content":{"lockupViewModel":{"contentId":"$id","contentImage":{"thumbnailViewModel":{
            "image":{"sources":[{"url":"small","width":360},{"url":"large","width":720}]},
            "overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$badge"}}]}},{}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"Title $id"},"metadata":{"contentMetadataViewModel":{"metadataRows":[
            ${channel?.let { """{"metadataParts":[{"text":{"content":"$it","commandRuns":[{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UC1"}}}}]}}]},""" }.orEmpty()}{"metadataParts":[${parts.joinToString { """{"text":{"content":"$it"}}""" }}]}
            ${if (members) """,{"badges":[{"badgeViewModel":{"badgeText":"Members only"}}]}""" else ""}]}}}}}}}}"""

    private fun more(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""

    private fun chip(name: String) = """{"chipViewModel":{"text":"$name","tapCommand":{"innertubeCommand":{"continuationCommand":{"token":"to $name"}}}}}"""

    private fun page(chips: String, vararg tabs: String) = channelPageIn(
        """{"header":{"pageHeaderRenderer":{"content":{"pageHeaderViewModel":{
            "banner":{"imageBannerViewModel":{"image":{"sources":[{"url":"https://yt3/b=w320","width":320},{"url":"https://yt3/b=w1060","width":1060}]}}},
            "image":{"decoratedAvatarViewModel":{"avatar":{"avatarViewModel":{"image":{"sources":[{"url":"https://yt3/x=s72-c","width":72}]}}}}},
            "metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"@name"}}]},
            {"metadataParts":[{"text":{"content":"17.3M subscribers"}},{"text":{"content":"1.7K videos"}}]}]}},
            "description":{"descriptionPreviewViewModel":{"description":{"content":"The start of the text "},"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":${more("info")}}}}}}}}}},
            "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[${tabs.joinToString("") { """{"tabRenderer":{"title":"$it"}},""" }}
            {"tabRenderer":{"title":"Home","content":{"richGridRenderer":{"header":{"chipBarViewModel":{"chips":[$chips]}},
            "contents":[${video("a", "13:47", "83K views", "8 days ago")},${video("b", "1:00", "1 day ago", members = true)},${more("next")}]}}}},{}]}}}""",
    )

    @Test
    fun `reads the head and the videos without those for members`() {
        val page = page("", "Videos")
        assertEquals("https://yt3/x=s176-c", page.picture)
        assertEquals("https://yt3/b=w1060", page.banner)
        assertEquals("17.3M subscribers", page.subscribers)
        assertEquals(listOf("The start of the text", "info"), listOf(page.line, page.info))
        val video = page.videos.items.single()
        assertEquals(listOf("a", "Title a", "83K views", "8 days", "13:47", "small"), listOf(video.id, video.title, video.views, video.age, video.length, video.thumbnail))
        assertEquals("next", page.videos.next)
    }

    @Test
    fun `tells when a video starts instead of its age`() {
        fun read(vararg parts: String) = channelVideosIn("""{"items":[${video("a", "Upcoming", *parts)}]}""").items.single().let { listOf(it.views, it.age, it.start) }
        assertEquals(listOf(null, null, 1_798_747_200_000), read("Premieres 12/31/26, 8:00\u202fPM"))
        assertEquals(listOf("1 waiting", null, 1_798_977_600_000), read("1 waiting", "Scheduled for 1/3/27, 12:00\u202fPM"))
        assertEquals(listOf(null, null, null), read("Coming soon"))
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
        assertEquals(listOf("c", "4.6K watching", null, "Live", null), following.items.single().let { listOf(it.id, it.views, it.age, it.length, following.next) })
        val other = channelVideosIn(
            """{"onResponseReceivedActions":[{"reloadContinuationItemsCommand":{"continuationItems":[{}]}},
                {"reloadContinuationItemsCommand":{"continuationItems":[${video("d", "54:42", "84K views", "Streamed 1 month ago")},${more("2")}]}}]}""",
        )
        assertEquals(listOf("d", "1 month", "2"), other.items.single().let { listOf(it.id, it.age, other.next) })
    }

    @Test
    fun `reads the Shorts`() {
        assertEquals(listOf(true, false), listOf(page("", "Videos", "Shorts").shorts, page("", "Videos").shorts))
        val page = channelVideosIn(
            """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"title":"Shorts","content":{"richGridRenderer":{"contents":[
                {"richItemRenderer":{"content":{"shortsLockupViewModel":{"onTap":{"innertubeCommand":{"reelWatchEndpoint":{"videoId":"s"}}},
                "overlayMetadata":{"primaryText":{"content":"A Short"}},
                "thumbnailViewModel":{"thumbnailViewModel":{"image":{"sources":[{"url":"tall","width":405}]}}}}}}},${more("next")}]}}}}]}}}""",
        )
        assertEquals(listOf("s", "A Short", null, null, "tall", true), page.items.single().let { listOf(it.id, it.title, it.age, it.length, it.thumbnail, it.short) })
        assertEquals("next", page.next)
    }

    @Test
    fun `finds the videos in a search but no Shorts and none for members`() {
        fun found(id: String, style: String = "DEFAULT", badge: String = "CC", more: String = "") =
            """{"itemSectionRenderer":{"contents":[{"videoRenderer":{"videoId":"$id",$more"title":{"runs":[{"text":"A "},{"text":"title"}]},
                "publishedTimeText":{"simpleText":"Streamed 2 years ago"},"shortViewCountText":{"simpleText":"8.1K views"},"thumbnail":{"thumbnails":[{"url":"small","width":168},{"url":"large","width":336}]},
                "badges":[{"metadataBadgeRenderer":{"label":"$badge"}}],
                "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"style":"$style","text":{"simpleText":"9:06"}}},{}]}}]}}"""
        fun page(items: String) = channelVideosIn(
            """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{},{"expandableTabRenderer":{"content":{"sectionListRenderer":{"contents":[$items]}}}}]}}}""",
        )
        val page = page("${found("a")},${found("b", "SHORTS")},${found("c", badge = "Members only")},${more("next")}")
        assertEquals(listOf("a", "A title", "8.1K views", "2 years", "9:06", "large"), page.items.single().let { listOf(it.id, it.title, it.views, it.age, it.length, it.thumbnail) })
        assertEquals("next", page.next)
        assertEquals(1_798_747_200_000, page(found("d", "UPCOMING", more = """"upcomingEventData":{"startTime":"1798747200"},""")).items.single().start)
        assertEquals(listOf(emptyList<Any>(), null), page("""{"itemSectionRenderer":{"contents":[{}]}}""").let { listOf(it.items, it.next) })
    }

    @Test
    fun `reads the lists of every kind`() {
        assertEquals(listOf(Kind.Releases, Kind.Playlists), page("", "Videos", "Playlists", "Releases").lists)
        val page = playlistsIn(
            """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"richGridRenderer":{"contents":[
                {"richItemRenderer":{"content":{"playlistRenderer":{"playlistId":"album","title":{"simpleText":"An album"},
                "thumbnailRenderer":{"playlistCustomThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"180","width":180},{"url":"640","width":640},{"url":"1200","width":1200}]}}},
                "thumbnailOverlays":[{"thumbnailOverlayBottomPanelRenderer":{"text":{"simpleText":"3 songs"}}},{}]}}}},
                {"richItemRenderer":{"content":{"lockupViewModel":{"contentId":"list","contentImage":{"collectionThumbnailViewModel":{"primaryThumbnail":{"thumbnailViewModel":{
                "image":{"sources":[{"url":"240","width":240},{"url":"480","width":480}]},
                "overlays":[{"thumbnailOverlayBadgeViewModel":{"thumbnailBadges":[{"thumbnailBadgeViewModel":{"text":"15 videos"}}]}}]}}}},
                "metadata":{"lockupMetadataViewModel":{"title":{"content":"A list"}}}}}}},${more("next")}]}}}}]}}}""",
        )
        assertEquals(
            listOf(listOf("list", "A list", "15 videos", "240"), listOf("album", "An album", "3 songs", "640")),
            page.items.map { listOf(it.id, it.title, it.count, it.thumbnail) },
        )
        assertEquals("next", page.next)
    }

    @Test
    fun `follows a list beyond its first videos`() {
        val answer =
            """{"contents":[${video("a", "1:00", "3K views", "2 years ago", channel = "Name")},{"continuationItemViewModel":{"continuationCommand":
                {"innertubeCommand":{"continuationCommand":{"token":"next"}}}}}]}"""
        val page = playlistVideosIn(answer)
        assertEquals(listOf("a", "Name", "UC1", "3K views", "2 years", "next"), page.items.single().let { listOf(it.id, it.channel, it.channelId, it.views, it.age, page.next) })
        fun ownerIn(by: String) = playlistPageIn("""{"sidebar":{"playlistSidebarRenderer":{"items":[{"playlistSidebarPrimaryInfoRenderer":{"title":{"runs":[{"text":"A list"}]},"stats":[{"runs":[{"text":"182"},{"text":" videos"}]},{"simpleText":"5 views"}]}},{"playlistSidebarSecondaryInfoRenderer":{"videoOwner":{"videoOwnerRenderer":$by}}}]}},${answer.drop(1)}""")
        val owned = ownerIn(
            """{"thumbnail":{"thumbnails":[{"url":"https://yt3/x=s48-c","width":48},{"url":"https://yt3/x=s176-c","width":176}]},
                "title":{"runs":[{"text":"Name","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1"}}}]}}""",
        )
        assertEquals(listOf("UC1", "Name", "https://yt3/x=s176-c"), owned.owner?.run { listOf(id, name, picture) })
        assertEquals(listOf("A list", "182 videos", "a"), listOf(owned.title, owned.count, owned.videos.items.single().id))
        assertEquals(null, ownerIn("""{"title":{"runs":[{"text":"Several"}]}}""").owner)
        val course = playlistVideosIn(video("a", "1:00", "3K views", "2 years ago"))
        assertEquals(listOf(null, null), listOf(channelVideosIn(answer), course).map { it.items.single().channel })
    }

    @Test
    fun `reads posts with what is attached to them`() {
        assertEquals(listOf(true, false), listOf(page("", "Posts").posts, page("", "Videos").posts))
        fun post(id: String, attached: String, text: String = "", reply: String = "", count: String = "") = """{"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{"postId":"$id",$count
            "contentText":{$text},"publishedTimeText":{"runs":[{"text":"1 day ago"}]},"voteCount":{"simpleText":"1.4K"},"actionButtons":{"commentActionButtonsRenderer":{"replyButton":{"buttonRenderer":{$reply}}}},
            "backstageAttachment":{$attached}}}}}"""
        fun image(name: String) = """"backstageImageRenderer":{"image":{"thumbnails":[{"url":"small","width":288},{"url":"$name","width":800},{"url":"large","width":1600}]}}"""
        val text = """"runs":[{"text":"See "},{"text":"youtu.be/a","navigationEndpoint":{"watchEndpoint":{"videoId":"a"}}},
            {"text":"shop","navigationEndpoint":{"urlEndpoint":{"url":"https://www.youtube.com/redirect?q=https%3A%2F%2Fshop.example"}}},
            {"text":"@name","navigationEndpoint":{"browseEndpoint":{"browseId":"UCname"}}},{"text":"#tag","navigationEndpoint":{"browseEndpoint":{"browseId":"FEhashtag"}}}]"""
        val detail = """"navigationEndpoint":{"browseEndpoint":{"browseId":"FEpost_detail","params":"page"}}"""
        val page = postsIn(
            """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
                ${post("image", image("one"), text, """"text":{"simpleText":"1K"},$detail""")},${post("images", """"postMultiImageRenderer":{"images":[{${image("one")}},{${image("two")}}]}""", reply = detail, count = """"commentCount":{"simpleText":"2K"},""")},
                ${post("quiz", """"quizRenderer":{"choices":[{"text":{"runs":[{"text":"No"}]},"isCorrect":false,"explanation":{"runs":[{"text":"It "},{"text":"is"}]}},{"text":{"runs":[{"text":"Yes"}]},"isCorrect":true}],"totalVotes":{"simpleText":"6.8K answered"}}""")},
                ${post("video", """"videoRenderer":{"videoId":"v","title":{"runs":[{"text":"A video"}]}}""")},${more("next")}]}}]}""",
        )
        val (image, images, quiz, video) = page.items
        assertEquals(listOf("image", "1 day", "1.4K", listOf("one")), listOf(image.id, image.age, image.likes, image.images))
        assertEquals(
            listOf(listOf("See ", null), listOf("youtu.be/a", "a"), listOf("shop", "https://shop.example"), listOf("@name", "UCname"), listOf("#tag", null)),
            image.text.map { listOf(it.text, it.video ?: it.url ?: it.channel) },
        )
        assertEquals(listOf(listOf("1K", "page"), listOf("2K", "page"), null), listOf(image, images, quiz).map { it.comments?.let { listOf(it.count, it.page) } })
        assertEquals(listOf("one", "two"), images.images)
        assertEquals(listOf("No" to false, "Yes" to true), quiz.choices.map { it.text to it.right })
        assertEquals(listOf("6.8K answered", "It is", "A video", "next"), listOf(quiz.votes, quiz.explanation.joinToString("") { it.text }, video.video?.title, page.next))
    }

    @Test
    fun `reads the page of a post with who wrote it`() {
        fun page(more: String) = postPageIn(
            """{"contents":[{"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{"postId":"a","contentText":{"runs":[{"text":"Hi"}]},"authorText":{"runs":[{"text":"Name"}]},
                "authorEndpoint":{"browseEndpoint":{"browseId":"UC1"}},"authorThumbnail":{"thumbnails":[{"url":"//yt3/x=s32","width":32},{"url":"//yt3/x=s76","width":76}]}}}}}$more]}""",
            "page",
        )!!
        val open = page(",${more("token")}")
        assertEquals(listOf("UC1", "Name", "https://yt3/x=s76"), open.owner.run { listOf(id, name, picture) })
        assertEquals(listOf("a", "", "page"), open.post.run { listOf(id, comments?.count, comments?.page) })
        assertEquals(null, page("").post.comments)
        assertEquals(null, postPageIn("{}", "page"))
    }

    private fun info(content: String) = channelInfoIn(
        """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[{"aboutChannelRenderer":{"metadata":{"aboutChannelViewModel":{$content}}}}]}}]}""",
    )

    @Test
    fun `reads the info and leads links straight to their site`() {
        val info = info(
            """"description":"All of\nthe text","country":"Austria","viewCountText":"2 views","videoCountText":"1 video",
            "joinedDateText":{"content":"Joined May 19, 2006"},"links":[{"channelExternalLinkViewModel":{"title":{"content":"Shop"},
            "link":{"content":"shop.example/a","commandRuns":[{"onTap":{"innertubeCommand":{"urlEndpoint":
            {"url":"https://www.youtube.com/redirect?event=channel_description&q=https%3A%2F%2Fshop.example%2Fa"}}}}]},
            "favicon":{"sources":[{"url":"16","width":16},{"url":"256","width":256},{"url":"64","width":64}]}}}]""",
        )
        assertEquals(
            listOf("All of\nthe text", "1 video", "2 views", "Joined May 19, 2006", "Austria"),
            listOf(info.text, info.videos, info.views, info.joined, info.country),
        )
        assertEquals(listOf("Shop", "shop.example/a", "https://shop.example/a", "64"), info.links.single().let { listOf(it.title, it.address, it.url, it.logo) })
    }

    @Test
    fun `reads the info of a channel that says nothing about itself`() {
        val info = info(""""viewCountText":"784 views"""")
        assertEquals(listOf(null, "784 views", null, emptyList<Any>()), listOf(info.text, info.views, info.country, info.links))
    }

    @Test
    fun `an answer without a channel is an error`() {
        assertFailsWith<SerializationException> { channelPageIn("{}") }
        assertFailsWith<SerializationException> { channelInfoIn("{}") }
    }
}
