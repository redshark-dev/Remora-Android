package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** `votes` counts those who chose, and `images` are squares. */
class Post(
    override val id: String,
    val text: List<Passage>,
    val age: String?,
    val likes: String?,
    val images: List<String>,
    val choices: List<Choice>,
    val votes: String?,
    val video: SearchResult?,
) : Entry

/** Only a quiz has a [right] one. */
class Choice(val text: String, val right: Boolean)

private const val CHOICES = "(totalVotes(simpleText,runs.text),choices"

private const val POST =
    "backstagePostThreadRenderer.post.backstagePostRenderer(postId,publishedTimeText.runs.text,voteCount.accessibility.accessibilityData.label," +
        "contentText.runs(text,navigationEndpoint(urlEndpoint.url,watchEndpoint.videoId,browseEndpoint.browseId))," +
        "backstageAttachment(backstageImageRenderer.image.thumbnails,postMultiImageRenderer.images.backstageImageRenderer.image.thumbnails," +
        "pollRenderer$CHOICES.text.runs.text),quizRenderer$CHOICES(text.runs.text,isCorrect)),$FOUND))"

internal const val POSTS_FIELDS =
    "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.sectionListRenderer.contents.itemSectionRenderer.contents($NEXT,$POST)," +
        "onResponseReceivedEndpoints.appendContinuationItemsAction.continuationItems($NEXT,$POST)"

internal fun postsIn(response: String): Batch<Post> {
    val answer = json.parseToJsonElement(response)
    val posts = answer.all("backstagePostRenderer").mapNotNull { post ->
        val attached = post["backstageAttachment"]
        val vote = attached?.find("pollRenderer") ?: attached?.find("quizRenderer")
        Post(
            post.text("postId") ?: return@mapNotNull null,
            (post.find("contentText")?.get("runs") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::passageIn) },
            post.words("publishedTimeText"),
            post.find("voteCount")?.find("accessibilityData")?.text("label"),
            attached?.all("image").orEmpty().mapNotNull { json.decodeFromJsonElement<Thumbnails>(it).atLeast(800) }.toList(),
            (vote?.get("choices") as? JsonArray).orEmpty().mapNotNull { choice ->
                (choice as? JsonObject)?.words("text")?.let { Choice(it, choice.text("isCorrect") == "true") }
            },
            vote?.words("totalVotes"),
            attached?.find("videoRenderer")?.let(::videoIn),
        )
    }
    return Batch(posts.toList(), answer.next)
}

private fun passageIn(run: JsonObject) = Passage(
    run.text("text").orEmpty(),
    run.find("urlEndpoint")?.text("url")?.let(::withoutRedirect),
    run.find("watchEndpoint")?.text("videoId"),
    channel = run.find("browseEndpoint")?.text("browseId")?.takeIf { it.startsWith("UC") },
)
