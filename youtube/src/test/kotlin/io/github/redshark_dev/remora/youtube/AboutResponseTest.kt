package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.SerializationException

class AboutResponseTest {
    @Test
    fun `reads what YouTube shows around a video`() {
        val text = "0:00 Intro\n(1:02:05) end\nOutro 2:00:00\n12:75 no\nToday at 10:00 we met\nHeute um 10:00 Uhr\n8:30 pm start\n😀: "
        val shown = listOf("https://studio.b...", "\u00A0\u00A0/\u00A0mrbeast\u00A0\u00A0", "\u00A0\u00A0\u00A0/\u00A0@mrbeast\u00A0\u00A0", "\u00A0\u00A0\u00A0•\u00A0A - B\u00A0\u00A0", "#blender")
        val targets = listOf(
            """"urlEndpoint":{"url":"https://www.youtube.com/redirect?event=video_description&q=https%3A%2F%2Fstudio.blender.org%2F&v=a"}""",
            """"urlEndpoint":{"url":"https://www.instagram.com/mrbeast"}""",
            """"browseEndpoint":{"browseId":"UCX6"}""",
            """"watchEndpoint":{"videoId":"9bZkp7q19f0"}""",
            """"browseEndpoint":{"browseId":"FEhashtag"}""",
        )
        var end = text.length
        val links = shown.zip(targets) { link, target -> link(end, link.length, target).also { end += link.length } }
        val start = text.length + shown[0].length
        val logos = listOf(logo(start + 1, "instagram"), logo(start + shown[1].length + 2, "youtube"), logo(start + shown[1].length + shown[2].length + 2, "youtube"))
        val about = aboutIn(
            answer(
                """"title":{"runs":[{"text":"Big Buck "},{"text":"#Bunny"}]},"viewCount":{"videoViewCountRenderer":{"shortViewCount":{"simpleText":"23M views"}}},"relativeDateText":{"simpleText":"12 years ago"},
                "dateText":{"simpleText":"Nov 10, 2014"},"videoActions":${likes("111K")}""",
                """"owner":{"videoOwnerRenderer":{"title":{"runs":[{"text":"Blender"}]},"thumbnail":{"thumbnails":[{"url":"https://yt3.ggpht.com/a=s48","width":48,"height":48},
                  {"url":"https://yt3.ggpht.com/a=s176","width":176,"height":176}]},"subscriberCountText":{"simpleText":"1.26M subscribers"}}},
                ${description(text + shown.joinToString(""), listOf(link(0, 4, """"watchEndpoint":{"videoId":"this"}""")) + links, logos)}""",
            ),
        )
        assertEquals(
            listOf("Big Buck #Bunny", "Blender", "https://yt3.ggpht.com/a=s176", "1.26M subscribers", "111K", "23M views", "12 years"),
            listOf(about.title, about.channel, about.avatar, about.subscribers, about.likes, about.views, about.age),
        )
        assertEquals(
            listOf(
                listOf("0:00", null, null, 0, null),
                listOf(" Intro\n(", null, null, null, null),
                listOf("1:02:05", null, null, 3725, null),
                listOf(") end\nOutro ", null, null, null, null),
                listOf("2:00:00", null, null, 7200, null),
                listOf("\n12:75 no\nToday at 10:00 we met\nHeute um 10:00 Uhr\n8:30 pm start\n😀: ", null, null, null, null),
                listOf("https://studio.b...", "https://studio.blender.org/", null, null, null),
                listOf("mrbeast", "https://www.instagram.com/mrbeast", null, null, "instagram"),
                listOf("@mrbeast", null, null, null, "youtube"),
                listOf("A - B", null, "9bZkp7q19f0", null, "youtube"),
                listOf("#blender", null, null, null, null),
            ),
            about.description.map { listOf(it.text, it.url, it.video, it.second, it.logo) },
        )
        assertEquals("UCX6", about.description.mapNotNull { it.channel }.single())
        assertEquals("#blender", about.description.mapNotNull { it.search }.single())
    }

    @Test
    fun `leaves out what YouTube does not know`() {
        fun numbers(about: About) = listOf(about.avatar, about.subscribers, about.likes, about.views, about.age)
        val nothing = aboutIn(answer("", ""))
        assertEquals(listOf(null, null, null, null, null), numbers(nothing))
        assertEquals(emptyList(), nothing.description)
        assertEquals(null, nothing.suggested)
        fun live(count: String, since: String) = aboutIn(
            answer(
                """"viewCount":{"videoViewCountRenderer":{"viewCount":{"runs":[{"text":"$count"},{"text":" watching now"}]}}},
                "dateText":{"simpleText":"Started streaming $since"},"videoActions":${likes("Like")}""",
                "",
            ),
        )
        assertEquals(listOf(null, null, null, "5.7K watching", "3 hours"), numbers(live("5,712", "3 hours ago")))
        assertEquals("Dec 25, 2026", live("370", "on Dec 25, 2026").age)
        assertEquals(
            listOf("370 watching", "2K watching", "23K watching", "1.2M watching"),
            listOf("370", "2,041", "23,724", "1,234,567").map { live(it, "3 hours ago").views },
        )
        val billions = aboutIn(answer(""""viewCount":{"videoViewCountRenderer":{"extraShortViewCount":{"simpleText":"6.1B"}}}""", ""))
        assertEquals("6.1B views", billions.views)
    }

    @Test
    fun `reads the related videos`() {
        fun card(id: String, type: String, rows: String, badge: String = "10:35", image: String = "{}") =
            """{"lockupViewModel":{"contentId":"$id","contentType":"LOCKUP_CONTENT_TYPE_$type","contentImage":{"thumbnailViewModel":{"overlays":[
            {"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$badge"}}]}}]}},"metadata":{"lockupMetadataViewModel":{
            "title":{"content":"Title"},"image":$image,"metadata":{"contentMetadataViewModel":{"metadataRows":[$rows]}}}}}}"""
        fun row(vararg parts: String) = """{"metadataParts":[${parts.joinToString()}]}"""
        val channel = row("""{"text":{"content":"Channel"}}""")
        val views = """{"text":{"content":"36M"},"accessibilityLabel":"36 million views"}"""
        val few = """{"text":{"content":"195 views"},"accessibilityLabel":"195 views"}"""
        val watching = """{"text":{"content":"6.1K watching"},"accessibilityLabel":"6.1 thousand watching"}"""
        fun avatar(name: String) = """{"avatarViewModel":{"image":{"sources":[{"url":"$name","width":68}]}}}"""
        val streamed = """{"text":{"content":"7mo ago"},"accessibilityLabel":"Streamed 7 months ago"}"""
        fun more(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""
        val cards = listOf(
            card("a", "VIDEO", "$channel,${row(views, streamed)},{}", image = """{"decoratedAvatarViewModel":{"avatar":${avatar("one")},"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UCa"}}}}}}}"""),
            card("b", "PLAYLIST", channel),
            """{"reelShelfRenderer":{}}""",
            card("c", "VIDEO", "$channel,${row(few)}", image = """{"avatarStackViewModel":{"avatars":[${avatar("first")},${avatar("second")}]}}"""),
            card("d", "VIDEO", "$channel,${row(watching)}", "LIVE"),
            card("u", "VIDEO", "$channel,${row("""{"text":{"content":"Premieres 12/31/26, 8:00\u202fPM"}}""")}", "Upcoming"),
            more("2"),
        )
        val about = aboutIn(answer("", "", cards.joinToString(), """"autoplay":{"autoplay":{"sets":[{"autoplayVideo":{"watchEndpoint":{"videoId":"c"}}}]}}"""))
        assertEquals("c", about.suggested)
        assertEquals(
            listOf(
                listOf("a", "Title", "Channel", "36M views", "7 months", "10:35", "one", "UCa"),
                listOf("c", "Title", "Channel", "195 views", null, "10:35", "first", null),
                listOf("d", "Title", "Channel", "6.1K watching", null, "Live", null, null),
                listOf("u", "Title", "Channel", null, null, "Upcoming", null, null),
            ),
            about.related.items.map { listOf(it.id, it.title, it.channel, it.views, it.age, it.length, it.picture, it.channelId) },
        )
        assertEquals(1_798_747_200_000, about.related.items.last().start)
        assertEquals("2", about.related.next)

        fun page(vararg items: String) = moreRelatedIn("""{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[${items.joinToString()}]}}]}""")
        val next = page(card("e", "VIDEO", channel), more("3"))
        assertEquals(listOf("e") to "3", next.items.map { it.id } to next.next)
        assertEquals(null, page(card("f", "VIDEO", channel)).next)
        assertFailsWith<SerializationException> { moreRelatedIn("{}") }
    }

    @Test
    fun `knows the addresses of channels`() {
        val channels = listOf("http://www.youtube.com/name", "http://www.youtube.com/user/name", "https://youtube.com/@name", "https://m.youtube.com/c/name/videos", "https://www.youtube.com/channel/UCa")
        val others = listOf("https://www.youtube.com/watch?v=a", "https://www.youtube.com/playlist?list=a", "https://www.youtube.com/shorts/a", "https://www.youtube.com/", "https://example.com/@name")
        assertEquals(channels, (channels + others).filter(::mayLeadToChannel))
    }

    @Test
    fun `reads chapters from the description`() {
        fun chapters(vararg lines: String) = aboutIn(
            answer("", description(lines.joinToString("\n"))),
        ).chapters.map { it.second to it.title }

        assertEquals(
            listOf(0 to "Intro", 105 to "2D lists (nested)", 3725 to "The range() function"),
            chapters("Live at 9:30 Uhr", "⌨️ (0:00) Intro", "Today at 1:00 we", "1:45 - 3:00 2D lists (nested)", "The range() function – [1:02:05]", "Correction 0:45 - wrong"),
        )
        assertEquals(emptyList(), chapters("0:00 Intro", "1:00 End"))
        assertEquals(emptyList(), chapters("1. Song 3:45", "2. Song 4:10", "3. Song 5:00"))
        assertEquals(emptyList(), chapters("0:00", "1:00", "2:00"))
    }

    @Test
    fun `reads the chapters that YouTube generates`() {
        fun chapters(key: String) = aboutIn(
            """{"playerOverlays":{"playerOverlayRenderer":{"decoratedPlayerBarRenderer":{"decoratedPlayerBarRenderer":{"playerBar":{"multiMarkersPlayerBarRenderer":{"markersMap":[
              {"key":"ANIMATION_ANNOTATION_MARKERS","value":{}},
              {"key":"$key","value":{"chapters":[{"chapterRenderer":{"title":{"simpleText":"Red Light"},"timeRangeStartMillis":0}},
                {"chapterRenderer":{"title":{"simpleText":"Honeycomb"},"timeRangeStartMillis":240000}}]}}]}}}}}}}""",
        ).generated.map { it.second to it.title }

        assertEquals(listOf(0 to "Red Light", 240 to "Honeycomb"), chapters("AUTO_CHAPTERS"))
        assertEquals(emptyList(), chapters("DESCRIPTION_CHAPTERS"))
    }

    private fun link(start: Int, length: Int, target: String) = """{"startIndex":$start,"length":$length,"onTap":{"innertubeCommand":{$target}}}"""

    private fun logo(start: Int, url: String) =
        """{"startIndex":$start,"length":0,"element":{"type":{"imageType":{"image":{"sources":[{"url":"$url"}]}}}}}"""

    private fun description(text: String, links: List<String> = emptyList(), logos: List<String> = emptyList()) =
        """"attributedDescription":{"content":"${text.replace("\n", "\\n")}","commandRuns":$links,"attachmentRuns":$logos}"""

    private fun likes(title: String) =
        """{"menuRenderer":{"topLevelButtons":[{"segmentedLikeDislikeButtonViewModel":{"likeButtonViewModel":{"likeButtonViewModel":{
        "toggleButtonViewModel":{"toggleButtonViewModel":{"defaultButtonViewModel":{"buttonViewModel":{"title":"$title"}}}}}}}},{}]}}"""

    private fun answer(primary: String, secondary: String, related: String = "", suggested: String = """"autoplay":{}""") =
        """{"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[
        {"videoPrimaryInfoRenderer":{$primary}},{"videoSecondaryInfoRenderer":{$secondary}},{}]}},
        "secondaryResults":{"secondaryResults":{"results":[$related]}},$suggested}}}"""
}
