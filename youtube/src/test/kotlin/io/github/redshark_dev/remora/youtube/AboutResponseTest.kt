package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals

class AboutResponseTest {
    @Test
    fun `reads what YouTube shows around a video`() {
        val about = aboutIn(
            answer(
                """{"itemSectionRenderer":{"contents":[{"videoMetadataRenderer":{
                "dateText":{"runs":[{"text":"12 years ago"}]},"shortViewCountText":{"runs":[{"text":"23M views"}]},
                "owner":{"videoOwnerRenderer":{"thumbnail":{"thumbnails":[{"url":"https://yt3.ggpht.com/a=s48","width":48,"height":48},
                  {"url":"https://yt3.ggpht.com/a=s176","width":176,"height":176}]},
                  "subscriberCountText":{"runs":[{"text":"1.26M subscribers"}]}}},
                "likeButton":{"likeButtonRenderer":{"likeCountText":{"runs":[{"text":"111K"}]}}},
                "description":{"runs":[{"text":"0:00 Intro\n(1:02:05) end\nOutro 2:00:00\n12:75 no\nToday at 10:00 we met\nHeute um 10:00 Uhr\n8:30 pm start\nMore: "},
                  {"text":"https://studio.b...","navigationEndpoint":{"urlEndpoint":{"url":"https://studio.blender.org/"}}},
                  {"text":"https://youtu.be/9bZkp7q19f0","navigationEndpoint":{"watchEndpoint":{"videoId":"9bZkp7q19f0"}}},
                  {"text":"#blender","navigationEndpoint":{}}]}}}]}}""",
            ),
        )
        assertEquals(
            listOf("https://yt3.ggpht.com/a=s176", "1.26M subscribers", "111K", "23M views", "12 years ago"),
            listOf(about.avatar, about.subscribers, about.likes, about.views, about.age),
        )
        assertEquals(
            listOf(
                listOf("0:00", null, null, 0),
                listOf(" Intro\n(", null, null, null),
                listOf("1:02:05", null, null, 3725),
                listOf(") end\nOutro ", null, null, null),
                listOf("2:00:00", null, null, 7200),
                listOf("\n12:75 no\nToday at 10:00 we met\nHeute um 10:00 Uhr\n8:30 pm start\nMore: ", null, null, null),
                listOf("https://studio.b...", "https://studio.blender.org/", null, null),
                listOf("https://youtu.be/9bZkp7q19f0", null, "9bZkp7q19f0", null),
                listOf("#blender", null, null, null),
            ),
            about.description.map { listOf(it.text, it.url, it.video, it.second) },
        )
    }

    @Test
    fun `leaves out what YouTube does not know`() {
        val about = aboutIn(answer(""))
        assertEquals(listOf(null, null, null, null, null), listOf(about.avatar, about.subscribers, about.likes, about.views, about.age))
        assertEquals(emptyList(), about.description)
    }

    @Test
    fun `reads chapters from the description`() {
        fun chapters(vararg lines: String) = aboutIn(
            answer("""{"videoMetadataRenderer":{"description":{"runs":[{"text":"${lines.joinToString("\\n")}"}]}}}"""),
        ).chapters.map { it.second to it.title }

        assertEquals(
            listOf(0 to "Intro", 105 to "2D lists (nested)", 3725 to "The range() function"),
            chapters("Live at 9:30 Uhr", "⌨️ (0:00) Intro", "Today at 1:00 we", "1:45 - 3:00 2D lists (nested)", "The range() function – [1:02:05]", "Correction 0:45 - wrong"),
        )
        assertEquals(emptyList(), chapters("0:00 Intro", "1:00 End"))
        assertEquals(emptyList(), chapters("1. Song 3:45", "2. Song 4:10", "3. Song 5:00"))
        assertEquals(emptyList(), chapters("0:00", "1:00", "2:00"))
    }

    private fun answer(section: String) =
        """{"contents":{"singleColumnWatchNextResults":{"results":{"watchNextTabbedResultsRenderer":{"tabs":[
        {"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$section]}}}},{"tabRenderer":{"content":{"sectionListRenderer":{}}}}]}}}}}"""
}
