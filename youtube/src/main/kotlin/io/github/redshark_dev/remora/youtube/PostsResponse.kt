package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** `votes` counts those who chose, `explanation` belongs to the right choice and `images` are squares. */
data class Post(
    override val id: String,
    val text: List<Passage>,
    val age: String?,
    val likes: String?,
    val images: List<String>,
    val choices: List<Choice>,
    val votes: String?,
    val explanation: List<Passage>,
    val video: SearchResult?,
    val comments: PostComments?,
) : Entry

/** How many there are, and the [page] of the post that knows their token. */
class PostComments(val count: String, val page: String)

/** Only a quiz has a [right] one. */
class Choice(val text: String, val right: Boolean)

private const val WORDS = "runs(text,navigationEndpoint(urlEndpoint.url,watchEndpoint.videoId,browseEndpoint.browseId))"

private const val CHOICES = "(totalVotes(simpleText,runs.text),choices"

private const val POST =
    "backstagePostThreadRenderer.post.backstagePostRenderer(postId,publishedTimeText.runs.text,voteCount.simpleText,commentCount.simpleText," +
        "actionButtons.commentActionButtonsRenderer.replyButton.buttonRenderer(text.simpleText,navigationEndpoint.browseEndpoint.params)," +
        "contentText.$WORDS," +
        "backstageAttachment(backstageImageRenderer.image.thumbnails,postMultiImageRenderer.images.backstageImageRenderer.image.thumbnails," +
        "pollRenderer$CHOICES.text.runs.text),quizRenderer$CHOICES(text.runs.text,isCorrect,explanation.$WORDS)),$FOUND))"

internal const val POSTS_FIELDS =
    "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.sectionListRenderer.contents.itemSectionRenderer.contents($NEXT,$POST)," +
        "onResponseReceivedEndpoints.appendContinuationItemsAction.continuationItems($NEXT,$POST)"

internal fun postsIn(response: String): Batch<Post> {
    val answer = json.parseToJsonElement(response)
    val posts = answer.all("backstagePostRenderer").mapNotNull { post ->
        val attached = post["backstageAttachment"]
        val reply = post.find("replyButton")?.find("buttonRenderer")
        val vote = attached?.find("pollRenderer") ?: attached?.find("quizRenderer")
        Post(
            post.text("postId") ?: return@mapNotNull null,
            passagesIn(post["contentText"]),
            post.words("publishedTimeText")?.let(::ageOf),
            post.words("voteCount"),
            attached?.all("image").orEmpty().mapNotNull { json.decodeFromJsonElement<Thumbnails>(it).atLeast(800) }.toList(),
            (vote?.get("choices") as? JsonArray).orEmpty().mapNotNull { choice ->
                (choice as? JsonObject)?.words("text")?.let { Choice(it, choice.text("isCorrect") == "true") }
            },
            vote?.words("totalVotes"),
            passagesIn(vote?.find("explanation")),
            attached?.find("videoRenderer")?.let(::videoIn),
            // YouTube answers in one of 2 forms: the number stands on the post or in its button.
            (post.words("commentCount") ?: reply?.words("text"))?.let { count -> reply?.find("browseEndpoint")?.text("params")?.let { PostComments(count, it) } },
        )
    }
    return Batch(posts.toList(), answer.next)
}

private fun passagesIn(text: JsonElement?) = ((text as? JsonObject)?.get("runs") as? JsonArray).orEmpty().map { run ->
    Passage(
        run.text("text").orEmpty(),
        run.find("urlEndpoint")?.text("url")?.let(::withoutRedirect),
        run.find("watchEndpoint")?.text("videoId"),
        channel = run.find("browseEndpoint")?.text("browseId")?.takeIf { it.startsWith("UC") },
    )
}
