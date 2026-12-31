package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** How many there are and the tokens that load them in each order. */
class Comments(val count: String, val top: String, val newest: String)

/** [replies] counts those that [token] loads. The channel of the video [loved] it with a heart. */
class Comment(
    override val id: String,
    val author: String,
    val channel: String?,
    val picture: String?,
    val creator: Boolean,
    val text: List<Passage>,
    val age: String?,
    val likes: String?,
    val replies: String?,
    val token: String?,
    val pinned: Boolean,
    val loved: Boolean,
) : Entry

internal const val COMMENTS =
    "engagementPanels.engagementPanelSectionListRenderer.header.engagementPanelTitleHeaderRenderer(contextualInfo.runs.text" +
        ",menu.sortFilterSubMenuRenderer.subMenuItems.serviceEndpoint.continuationCommand.token)"

private const val FOLLOWING =
    "continuationItemRenderer(continuationEndpoint.continuationCommand.token,button.buttonRenderer.command.continuationCommand.token)"

private const val ITEMS =
    "continuationItems(commentThreadRenderer(commentViewModel.commentViewModel(commentId,pinnedText),replies.commentRepliesRenderer.contents.$FOLLOWING)" +
        ",commentViewModel.commentId,$FOLLOWING)"

/** Makes a page about 10 times smaller. */
internal const val COMMENTS_FIELDS =
    "onResponseReceivedEndpoints(reloadContinuationItemsCommand.$ITEMS,appendContinuationItemsAction.$ITEMS)" +
        ",frameworkUpdates.entityBatchUpdate.mutations.payload(commentEntityPayload(properties(commentId,content(content,commandRuns(startIndex,length" +
        ",onTap.innertubeCommand(urlEndpoint.url,watchEndpoint(videoId,startTimeSeconds),browseEndpoint.browseId))),publishedTime,toolbarStateKey)" +
        ",author(channelId,displayName,avatarThumbnailUrl,isCreator),toolbar(likeCountNotliked,replyCount)),engagementToolbarStateEntityPayload(key,heartState))"

/** A video without comments has the tokens but no number, one with comments turned off has neither. */
internal fun commentsOf(answer: JsonElement): Comments? {
    val head = answer.all("engagementPanelTitleHeaderRenderer").firstOrNull { "menu" in it } ?: return null
    val tokens = ordersIn(head)
    return Comments(head.words("contextualInfo") ?: return null, tokens.getOrNull(0) ?: return null, tokens.getOrNull(1) ?: return null)
}

internal const val POST_COMMENTS_FIELDS = "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.sectionListRenderer.contents.itemSectionRenderer.contents.$NEXT"

internal const val POST_ORDERS_FIELDS =
    "onResponseReceivedEndpoints.reloadContinuationItemsCommand.continuationItems.commentsHeaderRenderer.sortMenu" +
        ".sortFilterSubMenuRenderer.subMenuItems.serviceEndpoint.continuationCommand.token"

internal fun ordersIn(answer: JsonElement) = (answer.find("sortFilterSubMenuRenderer")?.get("subMenuItems") as? JsonArray).orEmpty().mapNotNull { it.token }

/** The items only name the comments; what is in them stands elsewhere in the answer. */
internal fun commentsIn(response: String): Batch<Comment> {
    val answer = json.parseToJsonElement(response)
    val parts = (answer.all("reloadContinuationItemsCommand") + answer.all("appendContinuationItemsAction")).toList()
    if (parts.isEmpty()) throw SerializationException("The answer holds no comments")
    val items = parts.flatMap { it["continuationItems"] as? JsonArray ?: emptyList() }
    val contents = answer.all("commentEntityPayload").associateBy { it["properties"]?.text("commentId") }
    val loved = answer.all("engagementToolbarStateEntityPayload").filter { it.text("heartState") == "TOOLBAR_HEART_STATE_HEARTED" }.mapTo(HashSet()) { it.text("key") }
    val comments = items.mapNotNull { item ->
        val named = item.find("commentViewModel")?.let { it.find("commentViewModel") ?: it } ?: return@mapNotNull null
        val content = contents[named.text("commentId")] ?: return@mapNotNull null
        val properties = content["properties"] as? JsonObject ?: return@mapNotNull null
        val author = content["author"]
        val toolbar = content["toolbar"]
        Comment(
            named.text("commentId") ?: return@mapNotNull null,
            author?.text("displayName").orEmpty().removePrefix("@"),
            author?.text("channelId"),
            author?.text("avatarThumbnailUrl"),
            author?.text("isCreator") == "true",
            // YouTube links the times of the video itself, so any other is a time of day.
            properties["content"]?.let { text -> passagesIn(json.decodeFromJsonElement(text)) { listOf(Passage(it)) } }.orEmpty(),
            properties.text("publishedTime")?.let(::ageOf),
            toolbar?.text("likeCountNotliked")?.ifBlank { null },
            toolbar?.text("replyCount")?.ifBlank { null },
            item.find("replies")?.next,
            "pinnedText" in named,
            properties.text("toolbarStateKey") in loved,
        )
    }
    return Batch(comments, items.firstNotNullOfOrNull { (it as? JsonObject)?.get("continuationItemRenderer")?.token })
}
