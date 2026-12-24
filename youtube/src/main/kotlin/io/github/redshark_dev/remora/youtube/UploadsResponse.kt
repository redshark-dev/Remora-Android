package io.github.redshark_dev.remora.youtube

import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory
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
internal const val LENGTH_FIELDS =
    "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.richGridRenderer.contents.richItemRenderer.content.lockupViewModel" +
        "(contentId,contentImage.thumbnailViewModel.overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text)"

/** The length per video ID, or a word instead of it while a video is live or has yet to start. */
internal fun lengthsIn(response: String) = json.parseToJsonElement(response).all("lockupViewModel").mapNotNull { video ->
    val id = video["contentId"]?.jsonPrimitive?.content ?: return@mapNotNull null
    video.find("thumbnailBadgeViewModel")?.get("text")?.let { id to it.jsonPrimitive.content }
}.toMap()
