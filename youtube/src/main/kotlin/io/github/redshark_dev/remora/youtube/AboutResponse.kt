package io.github.redshark_dev.remora.youtube

import java.net.URLDecoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** What YouTube shows around a video but leaves out of the answer that plays it. */
@Serializable
data class About(
    val avatar: String?,
    val subscribers: String?,
    val likes: String?,
    val views: String?,
    val age: String?,
    val description: List<Passage>,
    val chapters: List<Chapter>,
    /** What YouTube made up itself, if the description names none. */
    val generated: List<Chapter> = emptyList(),
    @Transient val related: Batch<SearchResult> = Batch(emptyList(), null),
    /** The id of what YouTube would play next. It is one of [related]. */
    val suggested: String? = null,
    @Transient val comments: Comments? = null,
    /** The token of the chat of a past stream. */
    @Transient val replay: String? = null,
    /** The token of the chat of a stream that runs or has yet to start. */
    @Transient val liveChat: String? = null,
    @Transient val title: String = "",
    @Transient val channel: String = "",
)

@Serializable
class Chapter(val second: Int, val title: String)

/** A piece of a description, a comment or a chat message. It leads to a web page, a channel, another video, a second of this one, a [search], or nowhere. A [logo] stands for the site it leads to, or in place of a text that leads nowhere. */
@Serializable
class Passage(val text: String, val url: String? = null, val video: String? = null, val second: Int? = null, val channel: String? = null, val logo: String? = null, val search: String? = null)

private const val ABOUT = "contents.twoColumnWatchNextResults.results.results.contents"

private const val RELATED = "contents.twoColumnWatchNextResults.secondaryResults.secondaryResults.results"

private const val RELATED_VIDEO =
    "lockupViewModel(contentId,contentType" +
        ",contentImage.thumbnailViewModel.overlays.thumbnailBottomOverlayViewModel.badges.thumbnailBadgeViewModel.text" +
        ",metadata.lockupMetadataViewModel(title.content" +
        ",image(decoratedAvatarViewModel(avatar.avatarViewModel.image.sources,rendererContext.commandContext.onTap.innertubeCommand.browseEndpoint.browseId),avatarStackViewModel.avatars.avatarViewModel.image.sources),metadata.contentMetadataViewModel.metadataRows.metadataParts(text.content,accessibilityLabel)))"

internal const val RELATED_FIELDS = "$RELATED.$RELATED_VIDEO"

internal const val MORE_RELATED_FIELDS = "onResponseReceivedEndpoints.appendContinuationItemsAction.continuationItems($RELATED_VIDEO,$NEXT)"

/** Without it the answer is far larger. */
internal const val ABOUT_FIELDS =
    "$ABOUT.videoPrimaryInfoRenderer(title.runs.text,viewCount.videoViewCountRenderer(shortViewCount.simpleText,extraShortViewCount.simpleText,viewCount.runs.text),relativeDateText.simpleText,dateText.simpleText" +
        ",videoActions.menuRenderer.topLevelButtons.segmentedLikeDislikeButtonViewModel.likeButtonViewModel.likeButtonViewModel" +
        ".toggleButtonViewModel.toggleButtonViewModel.defaultButtonViewModel.buttonViewModel.title)" +
        ",$ABOUT.videoSecondaryInfoRenderer(owner.videoOwnerRenderer(title.runs.text,thumbnail.thumbnails,subscriberCountText.simpleText)" +
        ",attributedDescription(content,commandRuns(startIndex,length" +
        ",onTap.innertubeCommand(urlEndpoint.url,watchEndpoint.videoId,browseEndpoint.browseId))" +
        ",attachmentRuns(startIndex,element.type.imageType.image.sources.url)))" +
        ",contents.twoColumnWatchNextResults.autoplay.autoplay.sets.autoplayVideo.watchEndpoint.videoId" +
        ",playerOverlays.playerOverlayRenderer.decoratedPlayerBarRenderer.decoratedPlayerBarRenderer.playerBar.multiMarkersPlayerBarRenderer" +
        ".markersMap(key,value.chapters.chapterRenderer(title.simpleText,timeRangeStartMillis))" +
        ",$RELATED($RELATED_VIDEO,$NEXT),$COMMENTS,$CHAT"

internal fun aboutIn(response: String): About {
    val contents = json.parseToJsonElement(response)
    fun text(name: String, key: String = "simpleText") = contents.find(name)?.get(key)?.jsonPrimitive?.content
    fun titleOf(name: String) = contents.find(name)?.get("title")?.let { json.decodeFromJsonElement<Text>(it).toString() }.orEmpty()
    val avatar = contents.find("videoOwnerRenderer")?.get("thumbnail")?.let { json.decodeFromJsonElement<Thumbnails>(it).largest }
    val description = contents.find("attributedDescription")?.let { passagesIn(json.decodeFromJsonElement(it)) }.orEmpty()
    return About(
        avatar,
        text("subscriberCountText"),
        // Without a number the button is called "Like".
        text("buttonViewModel", "title")?.takeIf { it.any(Char::isDigit) },
        // Billions come without the word.
        text("shortViewCount") ?: text("extraShortViewCount")?.let { "$it views" } ?: contents.find("videoViewCountRenderer")?.find("viewCount")?.let(::viewersIn),
        (text("relativeDateText") ?: text("dateText"))?.let(::ageOf),
        description,
        chaptersIn(description.joinToString("") { it.text }),
        generatedIn(contents),
        relatedIn(contents),
        contents.find("autoplayVideo")?.find("watchEndpoint")?.text("videoId"),
        commentsOf(contents),
        chatOf(contents, replay = true),
        chatOf(contents, replay = false),
        titleOf("videoPrimaryInfoRenderer"),
        titleOf("videoOwnerRenderer"),
    )
}

/** A live video only has the exact number: "1,704", " watching now". */
private fun viewersIn(count: JsonObject): String? {
    val (number, word) = count["runs"]?.jsonArray?.mapNotNull { it.jsonObject.text("text") }?.takeIf { it.size == 2 } ?: return null
    val groups = number.split(',')
    val tenth = groups.getOrNull(1)?.first()?.takeIf { groups[0].length == 1 && it != '0' }
    return groups[0] + tenth?.let { ".$it" }.orEmpty() + listOf("", "K", "M")[groups.lastIndex] + word.removeSuffix(" now")
}

internal fun relatedIn(answer: JsonElement) = Batch(answer.all("lockupViewModel").mapNotNull(::relatedVideoIn).toList(), answer.next)

internal fun moreRelatedIn(response: String) =
    relatedIn(json.parseToJsonElement(response).find("appendContinuationItemsAction") ?: throw SerializationException("The answer holds no related videos"))

private fun relatedVideoIn(video: JsonObject): SearchResult? {
    if (video.text("contentType") != "LOCKUP_CONTENT_TYPE_VIDEO") return null
    val id = video.text("contentId") ?: return null
    val metadata = video.find("contentMetadataViewModel")
    val facts = metadata?.get("metadataRows")?.jsonArray?.flatMap { it.jsonObject["metadataParts"]?.jsonArray.orEmpty() }.orEmpty()
    val length = video.find("thumbnailBadgeViewModel")?.text("text")?.let(::lengthOf)
    return SearchResult(
        id,
        video.find("title")?.text("content") ?: return null,
        metadata?.find("text")?.text("content"),
        // The texts themselves are shortened to "24M" and "7mo ago".
        facts.firstNotNullOfOrNull { fact ->
            val spoken = fact.text("accessibilityLabel")?.takeIf(::countsViews) ?: return@firstNotNullOfOrNull null
            fact.find("text")?.text("content")?.let { if (countsViews(it)) it else "$it ${spoken.substringAfterLast(' ')}" }
        },
        facts.mapNotNull { it.text("accessibilityLabel") }.lastOrNull { it.endsWith(" ago") }?.let(::ageOf),
        length,
        "https://i.ytimg.com/vi_webp/$id/sddefault.webp",
        video.find("lockupMetadataViewModel")?.image,
        video.find("decoratedAvatarViewModel")?.find("browseEndpoint")?.text("browseId"),
        start = if (length == UPCOMING) facts.firstNotNullOfOrNull { it.find("text")?.text("content")?.let(::startOf) } else null,
    )
}

internal fun passagesIn(description: Description, unlinked: (String) -> List<Passage> = ::withTimes) = buildList {
    val text = description.content
    var end = 0
    for (run in description.commandRuns.sortedBy { it.startIndex }) {
        val range = run.startIndex until run.startIndex + run.length
        val shown = text.substring(range)
        val target = run.onTap.innertubeCommand
        val url = target.urlEndpoint?.url?.let(::withoutRedirect)
        val channel = target.browseEndpoint?.browseId?.takeIf { it.startsWith("UC") }
        val second = target.watchEndpoint?.startTimeSeconds?.takeIf { time.matches(shown) }
        val video = target.watchEndpoint?.videoId?.takeUnless { time.matches(shown) }
        val search = shown.takeIf { target.browseEndpoint?.browseId == "FEhashtag" }
        if (url == null && video == null && channel == null && second == null && search == null) continue
        val logo = description.attachmentRuns.firstOrNull { it.startIndex in range }?.element?.find("image")?.let { json.decodeFromJsonElement<Logo>(it) }?.sources?.firstOrNull()?.url
        if (range.first > end) addAll(unlinked(text.substring(end, range.first)))
        // YouTube leaves room for the logo and puts "/" or "•" behind it.
        add(Passage(if (logo == null) shown else shown.trim { it.isWhitespace() || it in "/•" }, url, video, second, channel, logo, search))
        end = range.last + 1
    }
    if (end < text.length) addAll(unlinked(text.substring(end)))
}

/** YouTube leads to other sites through a page of its own. */
internal fun withoutRedirect(url: String) =
    if (!url.startsWith("https://www.youtube.com/redirect?")) url
    else url.substringAfter('?').split('&').firstOrNull { it.startsWith("q=") }?.let { URLDecoder.decode(it.drop(2), Charsets.UTF_8) } ?: url

private val channelAddress = Regex("""https?://(?:www\.|m\.)?youtube\.com/(?:(?:@|c/|user/|channel/).+|[^/?]+/?)""")

/** YouTube gives most links to a channel its id, but not those with an old address. A bare name may also be a page of YouTube. */
fun mayLeadToChannel(address: String) = channelAddress.matches(address)

private val time = Regex("""(?<![\d:])(?:\d{1,2}:)?[0-5]?\d:[0-5]\d(?![\d:])(?!\s*(?:Uhr|[ap]\.?m)\b)""", RegexOption.IGNORE_CASE)

/** Descriptions put the times of a video at an edge of their line; amid a sentence it is a time of day. */
private fun atEdge(text: String, time: IntRange) =
    text.substring(0, time.first).substringAfterLast('\n').none(Char::isLetter) ||
        text.substring(time.last + 1).substringBefore('\n').none(Char::isLetter)

private fun secondsIn(time: String) = time.split(':').fold(0) { sum, part -> sum * 60 + part.toInt() }

/** YouTube reads them from the description too: at least 3 in order, the first at 0:00. */
private fun chaptersIn(description: String): List<Chapter> {
    val marks = description.lines().mapNotNull { line ->
        val match = time.find(line)?.takeIf { atEdge(line, it.range) } ?: return@mapNotNull null
        val after = time.replace(line.substring(match.range.last + 1), "").trimStart { it in " \t-–—:|•·.)]" }.trimEnd()
        val before = line.substring(0, match.range.first).trimStart().trimEnd { it in " \t-–—:|•·([" }
        val title = listOf(after, before).firstOrNull { it.any(Char::isLetterOrDigit) } ?: return@mapNotNull null
        Chapter(secondsIn(match.value), title)
    }.dropWhile { it.second > 0 }
    val end = (1..marks.lastIndex).firstOrNull { marks[it].second <= marks[it - 1].second } ?: marks.size
    return marks.take(end).takeIf { it.size >= 3 }.orEmpty()
}

private fun generatedIn(answer: JsonElement) = answer.find("multiMarkersPlayerBarRenderer")?.get("markersMap")?.jsonArray.orEmpty()
    .find { it.text("key") == "AUTO_CHAPTERS" }?.all("chapterRenderer").orEmpty()
    .map { Chapter((it.getValue("timeRangeStartMillis").jsonPrimitive.long / 1000).toInt(), it.getValue("title").text("simpleText").orEmpty()) }.toList()

private fun withTimes(text: String) = buildList {
    var end = 0
    for (match in time.findAll(text).filter { atEdge(text, it.range) }) {
        if (match.range.first > end) add(Passage(text.substring(end, match.range.first)))
        add(Passage(match.value, second = secondsIn(match.value)))
        end = match.range.last + 1
    }
    if (end < text.length) add(Passage(text.substring(end)))
}

@Serializable
internal class Description(val content: String = "", val commandRuns: List<Link> = emptyList(), val attachmentRuns: List<Attachment> = emptyList()) {
    @Serializable
    class Link(val startIndex: Int = 0, val length: Int, val onTap: Tap = Tap())

    @Serializable
    class Tap(val innertubeCommand: Target = Target())

    @Serializable
    class Target(val urlEndpoint: Page? = null, val watchEndpoint: Watch? = null, val browseEndpoint: Browse? = null)

    @Serializable
    class Page(val url: String)

    @Serializable
    class Watch(val videoId: String, val startTimeSeconds: Int? = null)

    @Serializable
    class Browse(val browseId: String)

    @Serializable
    class Attachment(val startIndex: Int = 0, val element: JsonObject)
}

@Serializable
private class Logo(val sources: List<Source> = emptyList()) {
    @Serializable
    class Source(val url: String)
}
