package io.github.redshark_dev.remora.youtube

import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** What a list shows of a video. `start` is known of one that has yet to begin. */
data class Facts(val title: String, val channel: String, val channelId: String, val seconds: Long, val published: Long?, val short: Boolean, val start: Long? = null)

private const val SLATE = "liveStreamability.liveStreamabilityRenderer.offlineSlate.liveStreamOfflineSlateRenderer"

/** Without streams and pictures, which are 97 % of the answer. */
internal const val FACTS_FIELDS =
    "playabilityStatus(status,reason,$SLATE.scheduledStartTime),videoDetails(title,lengthSeconds,author,channelId),microformat.playerMicroformatRenderer(publishDate,isShortsEligible)"

/** Null if the video is gone. One that does not play here still has its facts. */
internal fun factsIn(response: String): Facts? {
    val answer = json.decodeFromString<FactsResponse>(response)
    val video = answer.videoDetails
    if (video == null) {
        if ("not a bot" in answer.playabilityStatus.reason) throw Refused(answer.playabilityStatus.reason, 403)
        return null
    }
    val more = answer.microformat?.playerMicroformatRenderer
    return Facts(video.title, video.author, video.channelId, video.lengthSeconds, more?.publishDate?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }, more?.isShortsEligible == true, answer.playabilityStatus.liveStreamability?.scheduled)
}

@Serializable
private class FactsResponse(val playabilityStatus: Status, val videoDetails: Details? = null, val microformat: Microformat? = null) {
    @Serializable
    class Status(val reason: String = "", val liveStreamability: JsonObject? = null)

    @Serializable
    class Details(val title: String, val author: String, val channelId: String, val lengthSeconds: Long = 0)

    @Serializable
    class Microformat(val playerMicroformatRenderer: Renderer? = null)

    @Serializable
    class Renderer(val publishDate: String? = null, val isShortsEligible: Boolean = false)
}
