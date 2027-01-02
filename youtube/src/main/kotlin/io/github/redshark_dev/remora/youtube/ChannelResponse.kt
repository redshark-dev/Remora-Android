package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

enum class Sort { Latest, Popular, Oldest, Live }

/** Without a token it is the first page of a tab. */
class Order(val sort: Sort, internal val token: String? = null)

/** `orders` holds only those the channel has, `line` is the start of its text and `info` the token for all of it. */
data class ChannelPage(val name: String?, val picture: String?, val banner: String?, val subscribers: String?, val line: String?, val info: String?, val orders: List<Order>, val shorts: Boolean, val lists: List<Kind>, val posts: Boolean, val videos: Batch<SearchResult>)

class ChannelInfo(
    val text: String?,
    val videos: String?,
    val views: String?,
    val joined: String?,
    val country: String?,
    val links: List<Link>,
) {
    class Link(val title: String, val address: String, val url: String, val logo: String?)
}

internal const val NEXT = "continuationItemRenderer.continuationEndpoint.continuationCommand.token"

private const val LOCKUP =
    "lockupViewModel(contentId," +
        "contentImage.thumbnailViewModel(image.sources,overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text)," +
        "metadata.lockupMetadataViewModel(title.content,metadata.contentMetadataViewModel.metadataRows(badges.badgeViewModel.badgeText,metadataParts.text(content,commandRuns.onTap.innertubeCommand.browseEndpoint.browseId))))"

private const val VIDEO =
    "richItemRenderer.content(shortsLockupViewModel(onTap.innertubeCommand.reelWatchEndpoint.videoId,overlayMetadata.primaryText.content," +
        "thumbnailViewModel.thumbnailViewModel.image.sources),$LOCKUP)"

internal const val FOUND =
    "videoRenderer(videoId,title.runs.text,shortViewCountText(simpleText,runs.text),publishedTimeText.simpleText,thumbnail.thumbnails,upcomingEventData.startTime," +
        "badges.metadataBadgeRenderer.label,thumbnailOverlays.thumbnailOverlayTimeStatusRenderer(style,text))"

/** Without it the answer is about 15 times as large. */
internal const val CHANNEL_PAGE_FIELDS =
    "header.pageHeaderRenderer(pageTitle,content.pageHeaderViewModel" +
        "(banner.imageBannerViewModel.image.sources,image.decoratedAvatarViewModel.avatar.avatarViewModel.image.sources,metadata.contentMetadataViewModel.metadataRows.metadataParts.text.content," +
        "description.descriptionPreviewViewModel(description.content,rendererContext.commandContext.onTap.innertubeCommand.showEngagementPanelEndpoint" +
        ".engagementPanel.engagementPanelSectionListRenderer.content.sectionListRenderer.contents.itemSectionRenderer.contents" +
        ".continuationItemRenderer.continuationEndpoint.continuationCommand.token)))," +
        "contents.twoColumnBrowseResultsRenderer.tabs(expandableTabRenderer.content.sectionListRenderer.contents($NEXT,itemSectionRenderer.contents.$FOUND),tabRenderer(title,content.richGridRenderer(contents($NEXT,$VIDEO)," +
        "header.chipBarViewModel.chips.chipViewModel(text,tapCommand.innertubeCommand(continuationCommand.token," +
        "showSheetCommand.panelLoadingStrategy.inlineContent.sheetViewModel.content.listViewModel.listItems.listItemViewModel" +
        "(title.content,rendererContext.commandContext.onTap.innertubeCommand.commandExecutorCommand.commands.continuationCommand.token))))))," +
        "onResponseReceivedActions(appendContinuationItemsAction.continuationItems($NEXT,$VIDEO,itemSectionRenderer.contents.$FOUND),reloadContinuationItemsCommand.continuationItems($NEXT,$VIDEO))"

private const val MORE_OF_LIST = "continuationItemViewModel.continuationCommand.innertubeCommand.continuationCommand.token"

/** A list of nothing but Shorts is a grid. */
internal const val PLAYLIST_FIELDS =
    "sidebar.playlistSidebarRenderer.items(playlistSidebarPrimaryInfoRenderer(title(simpleText,runs.text),stats(simpleText,runs.text))," +
        "playlistSidebarSecondaryInfoRenderer.videoOwner.videoOwnerRenderer(title.runs(text,navigationEndpoint.browseEndpoint.browseId),thumbnail.thumbnails))," +
        "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.sectionListRenderer.contents($MORE_OF_LIST,itemSectionRenderer.contents($LOCKUP,$MORE_OF_LIST,richGridRenderer.contents.$VIDEO))," +
        "onResponseReceivedActions.appendContinuationItemsAction.continuationItems($LOCKUP,$MORE_OF_LIST,$VIDEO)"

internal const val CHANNEL_INFO_FIELDS =
    "onResponseReceivedEndpoints.appendContinuationItemsAction.continuationItems.aboutChannelRenderer.metadata.aboutChannelViewModel" +
        "(description,country,viewCountText,videoCountText,joinedDateText.content," +
        "links.channelExternalLinkViewModel(title.content,link(content,commandRuns.onTap.innertubeCommand.urlEndpoint.url),favicon.sources))"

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
    val preview = header?.find("descriptionPreviewViewModel")
    return ChannelPage(
        answer.find("pageHeaderRenderer")?.text("pageTitle"),
        header?.find("decoratedAvatarViewModel")?.image?.let(::avatar),
        header?.find("imageBannerViewModel")?.find("image")?.get("sources")?.let { Thumbnails(json.decodeFromJsonElement(it)).atLeast(1000) },
        header?.all("text")?.mapNotNull { it.text("content") }?.firstOrNull { "subscriber" in it },
        preview?.find("description")?.text("content")?.trim()?.ifEmpty { null },
        preview?.token,
        orders,
        "Shorts" in tabs,
        Kind.entries.filter { it.name in tabs },
        "Posts" in tabs,
        videosIn(answer),
    )
}

internal fun channelInfoIn(response: String): ChannelInfo {
    val info = json.parseToJsonElement(response).find("aboutChannelViewModel") ?: throw SerializationException("The answer holds no channel")
    return ChannelInfo(
        info.text("description")?.trim()?.ifEmpty { null },
        info.text("videoCountText"),
        info.text("viewCountText"),
        info.find("joinedDateText")?.text("content"),
        info.text("country"),
        info["links"]?.all("channelExternalLinkViewModel").orEmpty().mapNotNull { link ->
            val address = link.find("link")?.text("content") ?: return@mapNotNull null
            ChannelInfo.Link(
                link.find("title")?.text("content") ?: address,
                address,
                link.find("urlEndpoint")?.text("url")?.let(::withoutRedirect) ?: return@mapNotNull null,
                link.find("favicon")?.get("sources")?.let { Thumbnails(json.decodeFromJsonElement(it)).atLeast(64) },
            )
        }.toList(),
    )
}

internal fun channelVideosIn(response: String) = videosIn(json.parseToJsonElement(response))

/** An album names nobody who made it. `count` is worded like that of a [Playlist]. */
data class PlaylistPage(val title: String?, val count: String?, val owner: Owner?, val videos: Batch<SearchResult>)

class Owner(val id: String, val name: String, val picture: String?)

internal fun playlistPageIn(response: String): PlaylistPage {
    val answer = json.parseToJsonElement(response)
    val sidebar = answer.jsonObject["sidebar"]
    val head = sidebar?.find("playlistSidebarPrimaryInfoRenderer")
    // The head of a course has no picture of the channel.
    val owner = sidebar?.find("videoOwnerRenderer")?.let { by ->
        Owner(by.find("browseEndpoint")?.text("browseId") ?: return@let null, by.words("title") ?: return@let null, by["thumbnail"]?.let { json.decodeFromJsonElement<Thumbnails>(it).largest })
    }
    return PlaylistPage(head?.words("title"), (head?.get("stats") as? JsonArray)?.firstOrNull()?.let(::wordsIn), owner, videosIn(answer, named = true))
}

internal fun playlistVideosIn(response: String) = videosIn(json.parseToJsonElement(response), named = true)

/** Above the views of a video stands its channel, but not in a course. On the page of a channel it stands there only when several made the video. */
private fun videosIn(answer: JsonElement, named: Boolean = false): Batch<SearchResult> {
    // The head has a token too, that of the info.
    val list = JsonObject(answer.jsonObject - "header")
    val videos = list.all("lockupViewModel").mapNotNull { video ->
        if (video.all("badgeViewModel").any { it.text("badgeText")?.startsWith("Members") == true }) return@mapNotNull null
        val rows = (video.find("contentMetadataViewModel")?.get("metadataRows") as? JsonArray).orEmpty()
            .map { row -> row.all("text").mapNotNull { it.text("content") }.toList() }.filter { it.isNotEmpty() }
        val (views, times) = rows.lastOrNull().orEmpty().partition(::countsViews)
        val length = video.find("thumbnailBadgeViewModel")?.text("text")?.let(::lengthOf)
        SearchResult(
            video.text("contentId") ?: return@mapNotNull null,
            video.find("title")?.text("content") ?: return@mapNotNull null,
            if (named) rows.takeIf { it.size > 1 }?.first()?.first() else null,
            views.firstOrNull(),
            times.lastOrNull()?.takeIf { length != UPCOMING }?.let(::ageOf),
            length,
            video.image,
            channelId = video.find("contentMetadataViewModel")?.find("browseEndpoint")?.text("browseId"),
            start = if (length == UPCOMING) times.firstNotNullOfOrNull(::startOf) else null,
        )
    }
    val shorts = list.all("shortsLockupViewModel").mapNotNull { short ->
        SearchResult(
            short.find("reelWatchEndpoint")?.text("videoId") ?: return@mapNotNull null,
            short.find("primaryText")?.text("content") ?: return@mapNotNull null,
            null,
            null,
            null,
            null,
            short.image,
            short = true,
        )
    }
    // Only the search of a channel answers with these, and it mixes in its Shorts.
    val found = list.all("videoRenderer").mapNotNull(::videoIn)
    return Batch((videos + shorts + found).toList(), list.next)
}

internal fun videoIn(video: JsonObject): SearchResult? {
    val time = video.find("thumbnailOverlayTimeStatusRenderer")
    if (time?.text("style") == "SHORTS" || video.all("metadataBadgeRenderer").any { it.text("label") == "Members only" }) return null
    return SearchResult(
        video.text("videoId") ?: return null,
        video.words("title") ?: return null,
        null,
        video.words("shortViewCountText"),
        video.words("publishedTimeText")?.let(::ageOf),
        time?.words("text")?.let(::lengthOf),
        video["thumbnail"]?.let { json.decodeFromJsonElement<Thumbnails>(it) }?.largest,
        start = video.find("upcomingEventData")?.text("startTime")?.toLong()?.times(1_000),
    )
}
