package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** What YouTube shows around a video but leaves out of the answer that plays it. */
class About(
    val avatar: String?,
    val subscribers: String?,
    val likes: String?,
    val views: String?,
    val age: String?,
    val description: List<Passage>,
    val chapters: List<Chapter>,
)

class Chapter(val second: Int, val title: String)

/** A piece of a description. It leads to a web page, another video, a second of this one, or nowhere. */
class Passage(val text: String, val url: String? = null, val video: String? = null, val second: Int? = null)

/** Without it the answer is far larger. */
internal const val ABOUT_FIELDS =
    "contents.singleColumnWatchNextResults.results.watchNextTabbedResultsRenderer.tabs.tabRenderer.content.sectionListRenderer" +
        ".contents.itemSectionRenderer.contents.videoMetadataRenderer(owner.videoOwnerRenderer(thumbnail,subscriberCountText.runs)" +
        ",likeButton.likeButtonRenderer.likeCountText.runs,shortViewCountText.runs,dateText.runs" +
        ",description.runs(text,navigationEndpoint(urlEndpoint.url,watchEndpoint.videoId)))"

internal fun aboutIn(response: String): About {
    val video = json.parseToJsonElement(response).find("videoMetadataRenderer")
    fun text(name: String) = video?.find(name)?.let { json.decodeFromJsonElement<Text>(it).toString() }
    val avatar = video?.find("videoOwnerRenderer")?.get("thumbnail")?.let { json.decodeFromJsonElement<Thumbnails>(it).largest }
    val description = video?.find("description")?.let { json.decodeFromJsonElement<Description>(it) }?.runs.orEmpty().flatMap {
        val url = it.navigationEndpoint?.urlEndpoint?.url
        val other = it.navigationEndpoint?.watchEndpoint?.videoId
        if (url == null && other == null) withTimes(it.text) else listOf(Passage(it.text, url, other))
    }
    return About(avatar, text("subscriberCountText"), text("likeCountText"), text("shortViewCountText"), text("dateText"), description, chaptersIn(description.joinToString("") { it.text }))
}

private val time = Regex("""(?<![\d:])(?:\d{1,2}:)?[0-5]?\d:[0-5]\d(?![\d:])(?!\s*(?:Uhr|[ap]\.?m)\b)""", RegexOption.IGNORE_CASE)

/** Descriptions put the times of a video at an edge of their line; amid a sentence it is a time of day. */
private fun atEdge(text: String, time: IntRange) =
    text.substring(0, time.first).substringAfterLast('\n').none(Char::isLetter) ||
        text.substring(time.last + 1).substringBefore('\n').none(Char::isLetter)

private fun secondsIn(time: String) = time.split(':').fold(0) { sum, part -> sum * 60 + part.toInt() }

/** This client is not told the chapters. YouTube reads them from the description too: at least 3 in order, the first at 0:00. */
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

private fun withTimes(text: String) = buildList {
    var end = 0
    for (match in time.findAll(text).filter { atEdge(text, it.range) }) {
        if (match.range.first > end) add(Passage(text.substring(end, match.range.first)))
        add(Passage(match.value, second = secondsIn(match.value)))
        end = match.range.last + 1
    }
    if (end < text.length) add(Passage(text.substring(end)))
}

private fun JsonElement.find(name: String): JsonObject? = when (this) {
    is JsonObject -> this[name] as? JsonObject ?: values.firstNotNullOfOrNull { it.find(name) }
    is JsonArray -> firstNotNullOfOrNull { it.find(name) }
    else -> null
}

@Serializable
private class Description(val runs: List<Run> = emptyList()) {
    @Serializable
    class Run(val text: String, val navigationEndpoint: Target? = null)

    @Serializable
    class Target(val urlEndpoint: Page? = null, val watchEndpoint: Watch? = null)

    @Serializable
    class Page(val url: String)

    @Serializable
    class Watch(val videoId: String)
}
