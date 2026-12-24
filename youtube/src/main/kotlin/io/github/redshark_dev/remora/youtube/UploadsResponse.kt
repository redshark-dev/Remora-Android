package io.github.redshark_dev.remora.youtube

import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/** `published` is in milliseconds since 1970. */
class Upload(val id: String, val title: String, val published: Long, val short: Boolean)

internal fun uploadsIn(feed: String): List<Upload> {
    val entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(feed.byteInputStream()).getElementsByTagName("entry")
    return entries.elements().map { entry ->
        fun first(name: String) = entry.getElementsByTagName(name).elements().first()
        Upload(
            first("yt:videoId").textContent,
            first("title").textContent,
            OffsetDateTime.parse(first("published").textContent).toInstant().toEpochMilli(),
            "/shorts/" in first("link").getAttribute("href"),
        )
    }
}

private fun NodeList.elements() = List(length) { item(it) as Element }

/** Without it the answer is about 60 times as large. */
internal const val CHANNEL_FIELDS =
    "metadata.channelMetadataRenderer.avatar," +
        "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.richGridRenderer.contents.richItemRenderer.content.lockupViewModel" +
            "(contentId,contentImage.thumbnailViewModel.overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text)"

/**
 * `lengths` holds the last 30 videos by ID, with a word instead of the length while one is live or has yet to start.
 * Shorts and past live streams are missing.
 */
class Channel(val picture: String?, val lengths: Map<String, String>)

internal fun channelIn(response: String): Channel {
    val answer = json.parseToJsonElement(response)
    val lengths = answer.all("lockupViewModel").mapNotNull { video ->
        val id = video["contentId"]?.jsonPrimitive?.content ?: return@mapNotNull null
        video.find("thumbnailBadgeViewModel")?.get("text")?.let { id to it.jsonPrimitive.content }
    }.toMap()
    val picture = answer.find("avatar")?.let { json.decodeFromJsonElement<Thumbnails>(it).largest }?.let(::avatar)
    return Channel(picture, lengths)
}

/** The size asked for stands in the link, and no answer offers a fitting one. */
internal fun avatar(link: String) = link.replace(Regex("=s\\d+-"), "=s176-")
