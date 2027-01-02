package io.github.redshark_dev.remora.youtube

import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.decodeFromJsonElement
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/** `published` is in milliseconds since 1970. */
class Upload(val id: String, val title: String, val published: Long, val short: Boolean, val views: Long?)

internal fun uploadsIn(feed: String): List<Upload> {
    val entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(feed.byteInputStream()).getElementsByTagName("entry")
    return entries.elements().map { entry ->
        fun first(name: String) = entry.getElementsByTagName(name).elements().first()
        Upload(
            first("yt:videoId").textContent,
            first("title").textContent,
            OffsetDateTime.parse(first("published").textContent).toInstant().toEpochMilli(),
            "/shorts/" in first("link").getAttribute("href"),
            entry.getElementsByTagName("media:statistics").elements().firstOrNull()?.getAttribute("views")?.toLongOrNull(),
        )
    }
}

private fun NodeList.elements() = List(length) { item(it) as Element }

/** Without it the answer is about 60 times as large. */
internal const val CHANNEL_FIELDS =
    "metadata.channelMetadataRenderer(avatar,title)," +
        "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.richGridRenderer.contents.richItemRenderer.content.lockupViewModel" +
            "(contentId,contentImage.thumbnailViewModel.overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text," +
            "metadata.lockupMetadataViewModel.metadata.contentMetadataViewModel.metadataRows.metadataParts.text.content)"

/**
 * `lengths` holds the last 30 videos by ID, with a word instead of the length while one is live or has yet to start.
 * Shorts and past live streams are missing. `views` says how many watch those that are live, and `starts` when the others begin.
 */
class Channel(val name: String?, val picture: String?, val lengths: Map<String, String>, val views: Map<String, String>, val starts: Map<String, Long>)

internal fun channelIn(response: String): Channel {
    val answer = json.parseToJsonElement(response)
    val videos = answer.all("lockupViewModel").mapNotNull { video -> video.text("contentId")?.let { it to video } }.toList()
    val lengths = videos.mapNotNull { (id, video) -> video.find("thumbnailBadgeViewModel")?.text("text")?.let { id to lengthOf(it) } }.toMap()
    val views = videos.mapNotNull { (id, video) -> video.all("text").mapNotNull { it.text("content") }.firstOrNull(::countsViews)?.let { id to it } }.toMap()
    val starts = videos.filter { (id) -> lengths[id] == UPCOMING }.mapNotNull { (id, video) -> video.all("text").firstNotNullOfOrNull { it.text("content")?.let(::startOf) }?.let { id to it } }.toMap()
    val picture = answer.find("avatar")?.let { json.decodeFromJsonElement<Thumbnails>(it).largest }?.let(::avatar)
    return Channel(answer.find("channelMetadataRenderer")?.text("title"), picture, lengths, views, starts)
}

/** The size asked for stands in the link, and no answer offers a fitting one. */
internal fun avatar(link: String) = link.replace(Regex("=s\\d+-"), "=s176-")
