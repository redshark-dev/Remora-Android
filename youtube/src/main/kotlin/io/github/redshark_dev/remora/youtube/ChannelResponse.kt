package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

enum class Sort { Latest, Popular, Oldest, Live }

/** Without a token it is the first page of a tab. */
class Order(val sort: Sort, internal val token: String? = null)

/** `orders` holds only those the channel has. */
class ChannelPage(val picture: String?, val subscribers: String?, val orders: List<Order>, val videos: SearchPage)

private const val ITEMS =
    "(continuationItemRenderer.continuationEndpoint.continuationCommand.token,richItemRenderer.content.lockupViewModel(contentId," +
        "contentImage.thumbnailViewModel(image.sources,overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text)," +
        "metadata.lockupMetadataViewModel(title.content,metadata.contentMetadataViewModel.metadataRows(badges.badgeViewModel.badgeText,metadataParts.text.content))))"

/** Without it the answer is about 15 times as large. */
internal const val CHANNEL_PAGE_FIELDS =
    "header.pageHeaderRenderer.content.pageHeaderViewModel" +
        "(image.decoratedAvatarViewModel.avatar.avatarViewModel.image.sources,metadata.contentMetadataViewModel.metadataRows.metadataParts.text.content)," +
        "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer(title,content.richGridRenderer(contents$ITEMS," +
        "header.chipBarViewModel.chips.chipViewModel(text,tapCommand.innertubeCommand(continuationCommand.token," +
        "showSheetCommand.panelLoadingStrategy.inlineContent.sheetViewModel.content.listViewModel.listItems.listItemViewModel" +
        "(title.content,rendererContext.commandContext.onTap.innertubeCommand.commandExecutorCommand.commands.continuationCommand.token)))))," +
        "onResponseReceivedActions(appendContinuationItemsAction.continuationItems$ITEMS,reloadContinuationItemsCommand.continuationItems$ITEMS)"

internal fun channelPageIn(response: String): ChannelPage {
    val answer = json.parseToJsonElement(response)
    val tabs = answer.all("tabRenderer").mapNotNull { it.text("title") }.toSet()
    if (tabs.isEmpty()) throw SerializationException("The answer holds no channel")
    // Channels with videos for members hide the orders in a menu behind the first chip.
    val tokens = answer.all("listItemViewModel").associate { it["title"]?.text("content") to it.token } +
        answer.all("chipViewModel").associate { it.text("text") to it.token }
    val orders = buildList {
        if ("Videos" in tabs) {
            add(Order(Sort.Latest))
            for (sort in listOf(Sort.Popular, Sort.Oldest)) tokens[sort.name]?.let { add(Order(sort, it)) }
        }
        if ("Live" in tabs) add(Order(Sort.Live))
    }
    val header = answer.find("pageHeaderViewModel")
    return ChannelPage(
        header?.image?.let(::avatar),
        header?.all("text")?.mapNotNull { it.text("content") }?.firstOrNull { "subscriber" in it },
        orders,
        videosIn(answer),
    )
}

internal fun channelVideosIn(response: String) = videosIn(json.parseToJsonElement(response))

private fun videosIn(answer: JsonElement): SearchPage {
    val videos = answer.all("lockupViewModel").mapNotNull { video ->
        if (video.all("badgeViewModel").any { it.text("badgeText")?.startsWith("Members") == true }) return@mapNotNull null
        SearchResult(
            video.text("contentId") ?: return@mapNotNull null,
            video.find("title")?.text("content") ?: return@mapNotNull null,
            null,
            video.all("text").lastOrNull()?.text("content")?.removePrefix("Streamed "),
            video.find("thumbnailBadgeViewModel")?.text("text"),
            video.image,
        )
    }
    return SearchPage(videos.toList(), answer.find("continuationItemRenderer")?.token)
}

private fun JsonElement.text(name: String) = (this as? JsonObject)?.get(name)?.jsonPrimitive?.content

private val JsonElement.token get() = find("continuationCommand")?.text("token")

/** Enough for a small picture, a quarter of the data. */
private val JsonElement.image
    get() = find("image")?.let { it.find("image") ?: it }?.get("sources")?.let { Thumbnails(json.decodeFromJsonElement(it)).smallest }
