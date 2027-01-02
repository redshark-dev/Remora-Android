package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

interface Entry {
    val id: String
}

/** A part of a list, [next] leads to the one after it. */
class Batch<out T : Entry>(val items: List<T>, val next: String?)

/**
 * `views` reads "83K views", or "4.6K watching" while it is live, and `age` reads "8 days".
 * `length` is a word instead of a time for live streams and premieres, which begin at `start`, in milliseconds since 1970, if YouTube tells it.
 * `picture` is that of the channel.
 * The page of a channel leaves out its `channelId`, and so does any list for a video that several channels made.
 */
data class SearchResult(override val id: String, val title: String, val channel: String?, val views: String?, val age: String?, val length: String?, val thumbnail: String?, val picture: String? = null, val channelId: String? = null, val short: Boolean = false, val start: Long? = null) : Entry

/** Unlike the sharper pictures this one exists for every new video, but not for every old one. */
fun thumbnail(video: String) = "https://i.ytimg.com/vi_webp/$video/sddefault.webp"

internal fun searchPageIn(response: String): Batch<SearchResult> {
    val answer = json.decodeFromString<SearchResponse>(response)
    val sections = answer.contents?.list?.contents?.mapNotNull { it.section }
        ?: listOfNotNull(answer.continuation?.section).ifEmpty { throw SerializationException("The search answer holds no results") }
    val videos = sections.flatMap { it.contents }.mapNotNull { it.video }.map { video ->
        SearchResult(
            video.videoId,
            video.title.toString(),
            video.shortBylineText?.toString(),
            video.viewCountText?.toString()?.let(::shortened) ?: video.shortViewCountText?.toString(),
            video.publishedTimeText?.toString()?.let(::ageOf),
            video.thumbnailOverlays.firstNotNullOfOrNull { it.time }?.text?.toString()?.let(::lengthOf),
            video.thumbnail.largest,
            video.channelThumbnail.smallest,
            video.shortBylineText?.channel,
            start = video.upcomingEventData?.startTime?.times(1_000),
        )
    }
    return Batch(videos, sections.flatMap { it.continuations }.firstNotNullOfOrNull { it.next }?.continuation)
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
        val viewCountText: Text? = null,
        val shortViewCountText: Text? = null,
        val publishedTimeText: Text? = null,
        val channelThumbnail: Thumbnails = Thumbnails(),
        val thumbnail: Thumbnails = Thumbnails(),
        val thumbnailOverlays: List<Overlay> = emptyList(),
        val upcomingEventData: Event? = null,
    )

    @Serializable
    class Event(val startTime: Long? = null)

    @Serializable
    class Overlay(@SerialName("thumbnailOverlayTimeStatusRenderer") val time: Time? = null)

    @Serializable
    class Time(val text: Text? = null)
}
