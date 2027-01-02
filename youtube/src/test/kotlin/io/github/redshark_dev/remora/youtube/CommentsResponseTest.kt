package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.SerializationException

class CommentsResponseTest {
    @Test
    fun `reads a page in the order of its items`() {
        val text = "At 9:30 see 1:05, \u00A0@two\u00A0 #tag\n2:00"
        val links = listOf(
            link(text.indexOf("1:05"), 4, """"watchEndpoint":{"videoId":"v","startTimeSeconds":65}"""),
            link(text.indexOf("\u00A0@two"), 6, """"browseEndpoint":{"browseId":"UC2"}"""),
            link(text.indexOf("#tag"), 4, """"browseEndpoint":{"browseId":"FEhashtag"}"""),
        )
        val page = commentsIn(
            """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[{}]}},{"reloadContinuationItemsCommand":{"continuationItems":[
            ${thread("a", ""","pinnedText":"Pinned by @one"""", ""","replies":{"commentRepliesRenderer":{"contents":[${following("replies of a")}]}}""")},
            ${thread("b")},${thread("unknown")},${following("page 2")}]}}],
            ${contents(comment("b", "Hi", likes = " ", replies = ""), comment("a", text, links, "113K", "808", creator = true), heart("a", "HEARTED"), heart("b", "UNHEARTED"))}}""",
        )
        assertEquals("page 2", page.next)
        assertEquals(
            listOf(
                listOf("a", "name-a", "UCa", "picture-a", true, "7 years (edited)", "113K", "808", "replies of a", true, true),
                listOf("b", "name-b", "UCb", "picture-b", false, "7 years (edited)", null, null, null, false, false),
            ),
            page.items.map { listOf(it.id, it.author, it.channel, it.picture, it.creator, it.age, it.likes, it.replies, it.token, it.pinned, it.loved) },
        )
        assertEquals(
            listOf(
                listOf("At 9:30 see ", null, null, null),
                listOf("1:05", null, 65, null),
                listOf(", ", null, null, null),
                listOf("\u00A0@two\u00A0", null, null, "UC2"),
                listOf(" ", null, null, null),
                listOf("#tag", null, null, null),
                listOf("\n2:00", null, null, null),
            ),
            page.items.first().text.map { listOf(it.text, it.video, it.second, it.channel) },
        )
    }

    @Test
    fun `reads replies, and a page without any`() {
        fun page(vararg items: String) = commentsIn(
            """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[${items.joinToString()}]}}],${contents(comment("r", "Yes"))}}""",
        )
        val more = """{"continuationItemRenderer":{"button":{"buttonRenderer":{"command":{"continuationCommand":{"token":"more"}}}}}}"""
        val replies = page("""{"commentViewModel":{"commentId":"r"}}""", more)
        assertEquals(listOf("r") to "more", replies.items.map { it.id } to replies.next)
        val none = commentsIn("""{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{}}]}""")
        assertEquals(emptyList<Comment>() to null, none.items to none.next)
        assertFailsWith<SerializationException> { commentsIn("{}") }
    }

    @Test
    fun `knows the number of a video and the orders`() {
        fun head(number: String, menu: String) = aboutIn(
            """{"engagementPanels":[{"engagementPanelSectionListRenderer":{"header":{"engagementPanelTitleHeaderRenderer":{}}}},
            {"engagementPanelSectionListRenderer":{"header":{"engagementPanelTitleHeaderRenderer":{$number$menu}}}}]}""",
        ).comments
        fun order(token: String) = """{"serviceEndpoint":{"continuationCommand":{"token":"$token"}}}"""
        val number = """"contextualInfo":{"runs":[{"text":"5.2K"}]}"""
        val menu = """"menu":{"sortFilterSubMenuRenderer":{"subMenuItems":[${order("top")},${order("newest")}]}}"""
        assertEquals(listOf("5.2K", "top", "newest"), head("$number,", menu)?.let { listOf(it.count, it.top, it.newest) })
        assertNull(head("", menu))
        assertNull(head(number, ""))
    }

    private fun link(start: Int, length: Int, target: String) = """{"startIndex":$start,"length":$length,"onTap":{"innertubeCommand":{$target}}}"""

    private fun following(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""

    private fun thread(id: String, mark: String = "", replies: String = "") =
        """{"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentId":"$id"$mark}}$replies}}"""

    private fun comment(id: String, text: String, links: List<String> = emptyList(), likes: String = "1", replies: String = "", creator: Boolean = false) =
        """{"commentEntityPayload":{"properties":{"commentId":"$id","content":{"content":"${text.replace("\n", "\\n")}","commandRuns":$links},
        "publishedTime":"7 years ago (edited)","toolbarStateKey":"key-$id"},"author":{"channelId":"UC$id","displayName":"@name-$id",
        "avatarThumbnailUrl":"picture-$id","isCreator":$creator},"toolbar":{"likeCountNotliked":"$likes","replyCount":"$replies"}}}"""

    private fun heart(id: String, state: String) =
        """{"engagementToolbarStateEntityPayload":{"key":"key-$id","heartState":"TOOLBAR_HEART_STATE_$state"}}"""

    private fun contents(vararg payloads: String) =
        """"frameworkUpdates":{"entityBatchUpdate":{"mutations":[${payloads.joinToString { """{"payload":$it}""" }}]}}"""
}
