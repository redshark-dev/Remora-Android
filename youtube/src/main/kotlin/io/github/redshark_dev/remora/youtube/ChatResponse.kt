package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/** Was written when the stream was at [millis], which is 0 while it still runs. The [occasion] is what was paid or given, or a membership. */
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

/**
 * [all] is the token for every message instead of the top ones.
 * Only a running stream has [removed], the ids of messages and of channels that lost all of theirs, and a [pause] in ms until the next request.
 */
class Chat(val messages: Batch<ChatMessage>, val all: String?, val removed: Set<String>, val pause: Long?)

internal const val CHAT = "contents.twoColumnWatchNextResults.conversationBar.liveChatRenderer(continuations.reloadContinuationData.continuation,isReplay)"

private const val WHO = "authorName.simpleText,authorPhoto.thumbnails(url,width),authorBadges.liveChatAuthorBadgeRenderer.icon.iconType"

private const val WORDS =
    "message.runs(text,navigationEndpoint(urlEndpoint.url,watchEndpoint.videoId,browseEndpoint.browseId),emoji(emojiId,isCustomEmoji,shortcuts,image.thumbnails(url,width)))"

private const val ADDED =
    "addChatItemAction.item(" +
        "liveChatTextMessageRenderer(id,authorExternalChannelId,$WHO,$WORDS)" +
        ",liveChatPaidMessageRenderer(id,authorExternalChannelId,$WHO,$WORDS,purchaseAmountText.simpleText)" +
        ",liveChatPaidStickerRenderer(id,authorExternalChannelId,$WHO,purchaseAmountText.simpleText)" +
        ",liveChatMembershipItemRenderer(id,authorExternalChannelId,$WHO,$WORDS,headerPrimaryText.runs.text,headerSubtext(simpleText,runs.text))" +
        ",liveChatSponsorshipsGiftPurchaseAnnouncementRenderer(id,authorExternalChannelId,header.liveChatSponsorshipsHeaderRenderer($WHO,primaryText.runs.text))" +
        ",giftMessageViewModel(id,text.content,authorName.content,authorAvatar.avatarViewModel.image.sources(url,width)))"

/** Makes a page less than half as large. */
internal const val CHAT_FIELDS =
    "continuationContents.liveChatContinuation(continuations(liveChatReplayContinuationData.continuation" +
        ",invalidationContinuationData(continuation,timeoutMs),timedContinuationData(continuation,timeoutMs))" +
        ",header.liveChatHeaderRenderer.viewSelector.sortFilterSubMenuRenderer.subMenuItems.continuation.reloadContinuationData.continuation" +
        ",actions(replayChatItemAction(videoOffsetTimeMsec,actions.$ADDED),$ADDED,removeChatItemAction.targetItemId,removeChatItemByAuthorAction.externalChannelId))"

/** The token of the chat, if it is that of a past stream or, without [replay], of one that runs. */
internal fun chatOf(answer: JsonElement, replay: Boolean) =
    answer.find("liveChatRenderer")?.takeIf { (it.text("isReplay") == "true") == replay }?.find("reloadContinuationData")?.text("continuation")

internal fun chatIn(response: String): Chat {
    val chat = json.parseToJsonElement(response).find("liveChatContinuation") ?: throw SerializationException("The answer holds no chat")
    val orders = chat.find("sortFilterSubMenuRenderer")?.get("subMenuItems") as? JsonArray
    val actions = (chat["actions"] as? JsonArray).orEmpty()
    val next = listOf("liveChatReplayContinuationData", "invalidationContinuationData", "timedContinuationData").firstNotNullOfOrNull(chat::find)
    return Chat(
        Batch(actions.mapNotNull(::messageIn), next?.text("continuation")),
        orders?.getOrNull(1)?.find("reloadContinuationData")?.text("continuation"),
        actions.mapNotNullTo(HashSet()) {
            it.find("removeChatItemAction")?.text("targetItemId") ?: it.find("removeChatItemByAuthorAction")?.text("externalChannelId")
        },
        next?.text("timeoutMs")?.toLong(),
    )
}

private fun messageIn(action: JsonElement): ChatMessage? {
    val item = action.find("item")?.values?.firstOrNull() as? JsonObject ?: return null
    val millis = action.find("replayChatItemAction")?.text("videoOffsetTimeMsec")?.toLong() ?: 0
    val gift = action.find("giftMessageViewModel")
    if (gift != null) return ChatMessage(
        gift.text("id") ?: return null,
        millis,
        gift.find("authorName")?.text("content")?.trim()?.removePrefix("@") ?: return null,
        null,
        gift.find("authorAvatar")?.image,
        false,
        gift.find("text")?.text("content"),
        emptyList(),
    )
    val head = item.find("liveChatSponsorshipsHeaderRenderer") ?: item
    return ChatMessage(
        item.text("id") ?: return null,
        millis,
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
