package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/** Was written when the stream was at [millis]. The [occasion] is what was paid or given, or a membership. */
class ChatMessage(
    override val id: String,
    val millis: Long,
    val author: String,
    val channel: String?,
    val picture: String?,
    val creator: Boolean,
    val occasion: String?,
    val text: List<Passage>,
) : Entry

/** [all] is the token for every message instead of the top ones. */
class Chat(val messages: Batch<ChatMessage>, val all: String?)

internal const val REPLAY = "contents.twoColumnWatchNextResults.conversationBar.liveChatRenderer(continuations.reloadContinuationData.continuation,isReplay)"

private const val WHO = "authorName.simpleText,authorPhoto.thumbnails(url,width),authorBadges.liveChatAuthorBadgeRenderer.icon.iconType"

private const val WORDS =
    "message.runs(text,navigationEndpoint(urlEndpoint.url,watchEndpoint.videoId,browseEndpoint.browseId),emoji(emojiId,isCustomEmoji,shortcuts,image.thumbnails(url,width)))"

/** Makes a page less than half as large. */
internal const val CHAT_FIELDS =
    "continuationContents.liveChatContinuation(continuations.liveChatReplayContinuationData.continuation" +
        ",header.liveChatHeaderRenderer.viewSelector.sortFilterSubMenuRenderer.subMenuItems.continuation.reloadContinuationData.continuation" +
        ",actions.replayChatItemAction(videoOffsetTimeMsec,actions.addChatItemAction.item(" +
        "liveChatTextMessageRenderer(id,authorExternalChannelId,$WHO,$WORDS)" +
        ",liveChatPaidMessageRenderer(id,authorExternalChannelId,$WHO,$WORDS,purchaseAmountText.simpleText)" +
        ",liveChatPaidStickerRenderer(id,authorExternalChannelId,$WHO,purchaseAmountText.simpleText)" +
        ",liveChatMembershipItemRenderer(id,authorExternalChannelId,$WHO,$WORDS,headerPrimaryText.runs.text,headerSubtext(simpleText,runs.text))" +
        ",liveChatSponsorshipsGiftPurchaseAnnouncementRenderer(id,authorExternalChannelId,header.liveChatSponsorshipsHeaderRenderer($WHO,primaryText.runs.text)))))"

/** The token of the chat, unless the stream still runs. */
internal fun replayOf(answer: JsonElement) =
    answer.find("liveChatRenderer")?.takeIf { it.text("isReplay") == "true" }?.find("reloadContinuationData")?.text("continuation")

internal fun chatIn(response: String): Chat {
    val chat = json.parseToJsonElement(response).find("liveChatContinuation") ?: throw SerializationException("The answer holds no chat")
    val orders = chat.find("sortFilterSubMenuRenderer")?.get("subMenuItems") as? JsonArray
    return Chat(
        Batch((chat["actions"] as? JsonArray).orEmpty().mapNotNull(::messageIn), chat.find("liveChatReplayContinuationData")?.text("continuation")),
        orders?.getOrNull(1)?.find("reloadContinuationData")?.text("continuation"),
    )
}

private fun messageIn(action: JsonElement): ChatMessage? {
    val item = action.find("item")?.values?.firstOrNull() as? JsonObject ?: return null
    val head = item.find("liveChatSponsorshipsHeaderRenderer") ?: item
    return ChatMessage(
        item.text("id") ?: return null,
        action.find("replayChatItemAction")?.text("videoOffsetTimeMsec")?.toLong() ?: return null,
        head.words("authorName")?.removePrefix("@") ?: return null,
        item.text("authorExternalChannelId"),
        head["authorPhoto"]?.let { json.decodeFromJsonElement<Thumbnails>(it).largest },
        head["authorBadges"]?.all("icon").orEmpty().any { it.text("iconType") == "OWNER" },
        listOf("purchaseAmountText", "headerPrimaryText", "primaryText", "headerSubtext").firstNotNullOfOrNull(head::words),
        (item.find("message")?.get("runs") as? JsonArray).orEmpty().mapNotNull(::passageIn),
    )
}

private fun passageIn(run: JsonElement): Passage? {
    val emoji = run.find("emoji") ?: return Passage(
        run.text("text") ?: return null,
        run.find("urlEndpoint")?.text("url")?.let(::withoutRedirect),
        run.find("watchEndpoint")?.text("videoId"),
        channel = run.find("browseEndpoint")?.text("browseId")?.takeIf { it.startsWith("UC") },
    )
    // Only the picture tells what one of a channel shows. The id of any other is the character itself.
    if (emoji.text("isCustomEmoji") != "true") return emoji.text("emojiId")?.let { Passage(it) }
    return Passage(
        (emoji["shortcuts"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content.orEmpty(),
        logo = emoji["image"]?.let { json.decodeFromJsonElement<Thumbnails>(it).largest },
    )
}
