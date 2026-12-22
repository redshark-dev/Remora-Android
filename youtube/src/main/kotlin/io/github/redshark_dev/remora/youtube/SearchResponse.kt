package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class SearchPage(val videos: List<SearchResult>, val next: String?)

/** `length` is a word instead of a time for live streams and premieres. */
class SearchResult(val id: String, val title: String, val channel: String?, val age: String?, val length: String?, val thumbnail: String?)

internal fun searchPageIn(response: String): SearchPage {
    val answer = json.decodeFromString<SearchResponse>(response)
    val sections = answer.contents?.list?.contents?.mapNotNull { it.section }
        ?: listOfNotNull(answer.continuation?.section).ifEmpty { throw SerializationException("The search answer holds no results") }
    val videos = sections.flatMap { it.contents }.mapNotNull { it.video }.map { video ->
        SearchResult(
            video.videoId,
            video.title.toString(),
            video.shortBylineText?.toString(),
            video.publishedTimeText?.toString(),
            video.thumbnailOverlays.firstNotNullOfOrNull { it.time }?.text?.toString(),
            video.thumbnail.thumbnails.maxByOrNull { it.width }?.url,
        )
    }
    return SearchPage(videos, sections.flatMap { it.continuations }.firstNotNullOfOrNull { it.next }?.continuation)
}

internal fun suggestionsIn(response: String) =
    json.parseToJsonElement(response).jsonArray[1].jsonArray.map { it.jsonPrimitive.content }

@Serializable
private class SearchResponse(
    val contents: Contents? = null,
    @SerialName("continuationContents") val continuation: Continuation? = null,
) {
    @Serializable
    class Contents(@SerialName("sectionListRenderer") val list: SectionList)

    @Serializable
    class SectionList(val contents: List<SectionItem> = emptyList())

    @Serializable
    class SectionItem(@SerialName("itemSectionRenderer") val section: Section? = null)

    @Serializable
    class Continuation(@SerialName("itemSectionContinuation") val section: Section? = null)

    @Serializable
    class Section(val contents: List<Item> = emptyList(), val continuations: List<Next> = emptyList())

    @Serializable
    class Item(@SerialName("compactVideoRenderer") val video: Video? = null)

    @Serializable
    class Next(@SerialName("nextContinuationData") val next: Token? = null)

    @Serializable
    class Token(val continuation: String)

    @Serializable
    class Video(
        val videoId: String,
        val title: Text,
        val shortBylineText: Text? = null,
        val publishedTimeText: Text? = null,
        val thumbnail: Thumbnails = Thumbnails(),
        val thumbnailOverlays: List<Overlay> = emptyList(),
    )

    @Serializable
    class Overlay(@SerialName("thumbnailOverlayTimeStatusRenderer") val time: Time? = null)

    @Serializable
    class Time(val text: Text? = null)

    @Serializable
    class Thumbnails(val thumbnails: List<Thumbnail> = emptyList())

    @Serializable
    class Thumbnail(val url: String, val width: Int = 0)

    @Serializable
    class Text(val runs: List<Run> = emptyList()) {
        override fun toString() = runs.joinToString("") { it.text }
    }

    @Serializable
    class Run(val text: String)
}
