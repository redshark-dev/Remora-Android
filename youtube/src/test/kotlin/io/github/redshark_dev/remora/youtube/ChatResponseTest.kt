package io.github.redshark_dev.remora.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.SerializationException

class ChatResponseTest {
    private val badge = ""","authorBadges":[{"liveChatAuthorBadgeRenderer":{"icon":{"iconType":"OWNER"}}}]"""

    private fun who(name: String) =
        """"authorName":{"simpleText":"@$name"},"authorPhoto":{"thumbnails":[{"url":"small-$name","width":32},{"url":"large-$name","width":64}]}"""

    private fun said(millis: Int, kind: String, content: String) =
        """{"replayChatItemAction":{"videoOffsetTimeMsec":"$millis","actions":[{"addChatItemAction":{"item":{"$kind":{$content}}}}]}}"""

    private fun words(vararg runs: String) = ""","message":{"runs":[${runs.joinToString()}]}"""

    @Test
    fun `reads messages and what is paid or given in their order`() {
        val chat = chatIn(
            """{"continuationContents":{"liveChatContinuation":{"continuations":[{"playerSeekContinuationData":{"continuation":"seek"}},{"liveChatReplayContinuationData":{"continuation":"next"}}],
            "header":{"liveChatHeaderRenderer":{"viewSelector":{"sortFilterSubMenuRenderer":{"subMenuItems":[{"continuation":{"reloadContinuationData":{"continuation":"top"}}},
            {"continuation":{"reloadContinuationData":{"continuation":"all"}}}]}}}},"actions":[{},{"replayChatItemAction":{"videoOffsetTimeMsec":"0","actions":[{}]}},
            ${said(0, "liveChatTextMessageRenderer", """"id":"a","authorExternalChannelId":"UCa",${who("ann")}$badge${words("""{"text":"Hi"}""")}""")},
            ${said(9, "liveChatPaidMessageRenderer", """"id":"b",${who("bob")},"purchaseAmountText":{"simpleText":"€2.00"}""")},
            ${said(9, "liveChatMembershipItemRenderer", """"id":"c",${who("cat")},"headerPrimaryText":{"runs":[{"text":"Member for "},{"text":"2 months"}]},"headerSubtext":{"simpleText":"Fan"}""")},
            ${said(9, "liveChatMembershipItemRenderer", """"id":"d",${who("dan")},"headerSubtext":{"runs":[{"text":"Welcome to "},{"text":"Fans"},{}]}""")},
            ${said(10, "liveChatSponsorshipsGiftPurchaseAnnouncementRenderer", """"id":"e","authorExternalChannelId":"UCe","header":{"liveChatSponsorshipsHeaderRenderer":{${who("eve")},"primaryText":{"runs":[{"text":"Sent 5 gift memberships"}]}}}""")}]}}}""",
        )
        assertEquals("next" to "all", chat.messages.next to chat.all)
        assertEquals(
            listOf(
                listOf("a", 0L, "ann", "UCa", "large-ann", true, null, "Hi"),
                listOf("b", 9L, "bob", null, "large-bob", false, "€2.00", ""),
                listOf("c", 9L, "cat", null, "large-cat", false, "Member for 2 months", ""),
                listOf("d", 9L, "dan", null, "large-dan", false, "Welcome to Fans", ""),
                listOf("e", 10L, "eve", "UCe", "large-eve", false, "Sent 5 gift memberships", ""),
            ),
            chat.messages.items.map { listOf(it.id, it.millis, it.author, it.channel, it.picture, it.creator, it.occasion, it.text.joinToString("") { part -> part.text }) },
        )
    }

    @Test
    fun `reads links and emoji within a message`() {
        val message = words(
            """{"text":"See "}""",
            """{"text":"ko-fi.com/a","navigationEndpoint":{"urlEndpoint":{"url":"https://www.youtube.com/redirect?event=live_chat&q=https%3A%2F%2Fko-fi.com%2Fa"}}}""",
            """{"text":"a video","navigationEndpoint":{"watchEndpoint":{"videoId":"v"}}}""",
            """{"emoji":{"emojiId":"😀","shortcuts":[":grinning:"],"image":{"thumbnails":[{"url":"svg"}]}}}""",
            """{"emoji":{"emojiId":"UC1/x","isCustomEmoji":true,"shortcuts":[":cat:"],"image":{"thumbnails":[{"url":"24","width":24},{"url":"48","width":48}]}}}""",
        )
        val chat = chatIn("""{"liveChatContinuation":{"actions":[${said(1, "liveChatTextMessageRenderer", """"id":"a",${who("ann")}$message""")}]}}""")
        assertEquals(
            listOf(
                listOf("See ", null, null, null),
                listOf("ko-fi.com/a", "https://ko-fi.com/a", null, null),
                listOf("a video", null, "v", null),
                listOf("😀", null, null, null),
                listOf(":cat:", null, null, "48"),
            ),
            chat.messages.items.single().text.map { listOf(it.text, it.url, it.video, it.logo) },
        )
    }

    @Test
    fun `ends where nothing follows`() {
        val end = chatIn("""{"continuationContents":{"liveChatContinuation":{"continuations":[{"playerSeekContinuationData":{"continuation":"seek"}}]}}}""")
        assertEquals(emptyList<ChatMessage>() to null, end.messages.items to end.messages.next)
        assertFailsWith<SerializationException> { chatIn("{}") }
    }

    @Test
    fun `reads what a running stream adds and removes`() {
        val chat = chatIn(
            """{"continuationContents":{"liveChatContinuation":{"continuations":[{"invalidationContinuationData":{"timeoutMs":10000,"continuation":"next"}}],"actions":[
            {"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"a","authorExternalChannelId":"UCa",${who("ann")}${words("""{"text":"Hi"}""")}}}}},
            {"addChatItemAction":{"item":{"giftMessageViewModel":{"id":"b","text":{"content":"sent Rose"},"authorName":{"content":"@bob "},
            "authorAvatar":{"avatarViewModel":{"image":{"sources":[{"url":"bob","width":32}]}}}}}}},
            {"addChatItemAction":{}},{"liveChatReportModerationStateCommand":{}},
            {"removeChatItemAction":{"targetItemId":"c"}},{"removeChatItemByAuthorAction":{"externalChannelId":"UCd"}}]}}}""",
        )
        assertEquals("next" to 10_000L, chat.messages.next to chat.pause)
        assertEquals(setOf("c", "UCd"), chat.removed)
        assertEquals(
            listOf(listOf("a", "ann", "large-ann", null, "Hi"), listOf("b", "bob", "bob", "sent Rose", "")),
            chat.messages.items.map { listOf(it.id, it.author, it.picture, it.occasion, it.text.joinToString("") { part -> part.text }) },
        )
    }

    @Test
    fun `tells the chat of a past stream from that of a running one`() {
        fun chats(kind: String) = aboutIn(
            """{"contents":{"twoColumnWatchNextResults":{"conversationBar":{"liveChatRenderer":{$kind"continuations":[{"reloadContinuationData":{"continuation":"start"}}]}}}}}""",
        ).run { replay to liveChat }
        assertEquals("start" to null, chats(""""isReplay":true,"""))
        assertEquals(null to "start", chats(""))
        assertEquals(null to null, aboutIn("{}").run { replay to liveChat })
    }
}
