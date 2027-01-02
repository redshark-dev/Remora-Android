package io.github.redshark_dev.remora.youtube

import java.net.URI
import java.net.URLDecoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal val json = Json { ignoreUnknownKeys = true }

private val videoLink = Regex("""(?:[?&]v=|youtu\.be/|youtube\.com/(?:shorts|live|embed)/)([\w-]{11})(?![\w-])""")

/** The video a link points to, also when the link sits inside other text. */
fun videoId(text: String) = videoLink.find(text)?.groupValues?.get(1)

internal fun visitorIn(response: String) =
    json.decodeFromString<VisitorResponse>(response).responseContext.visitorData

internal fun dislikesIn(response: String) = json.decodeFromString<Votes>(response).dislikes

internal fun videoIn(response: String, id: String, visitor: String, youtube: YouTube, connectTo: (List<String>) -> Unit): Video {
    val player = json.decodeFromString<PlayerResponse>(response)
    val details = player.videoDetails
    if (player.playabilityStatus.status != "OK" || details == null) {
        val reason = player.playabilityStatus.reason ?: "This video is unavailable"
        if (details?.isUpcoming == true) {
            val video = Video(details.title, details.author, details.channelId, 0, false, details.thumbnail.largest, null, emptyList(), null, "", emptyMap(), emptyList(), null, false, visitor, emptyList(), emptyList(), youtube, id)
            throw NotStarted(video, player.playabilityStatus.liveStreamability?.scheduled, reason)
        }
        throw Unplayable(reason, passing = "not a bot" in reason)
    }
    val formats = player.streamingData?.adaptiveFormats.orEmpty().filter {
        it.url != null && it.initRange != null && it.indexRange != null &&
            !it.isHdr && !it.isDrc
    }
    val hls = player.streamingData?.hlsManifestUrl
    if (formats.isEmpty() && hls == null) throw Unplayable("YouTube sent no stream this app can play")
    val overHls = hls != null && (formats.isEmpty() || youtube.refusing)
    val servers = if (overHls) emptyList() else servers(formats[0].url!!)
    connectTo(servers)
    val stream = when {
        details.isLive -> Stream(true, details.isLiveDvrEnabled)
        details.isPostLiveDvr && overHls -> Stream(false, true)
        else -> null
    }
    val thumbnail = details.thumbnail.largest
    val storyboard = player.storyboards?.playerStoryboardSpecRenderer?.spec?.let(::storyboardIn)
    val picture = player.streamingData?.adaptiveFormats?.find { it.width != null }
    val captions = player.captions?.playerCaptionsTracklistRenderer
    val sounds = formats.ifEmpty { player.streamingData?.adaptiveFormats.orEmpty() }.mapNotNull { it.audioTrack }.distinctBy { it.id }.map { Sound(it.id, it.displayName.removeSuffix(" original"), it.audioIsDefault) }
    return Video(details.title, details.author, details.channelId, details.lengthSeconds, short(picture?.width, picture?.height, details.lengthSeconds), thumbnail, storyboard, captions?.tracks.orEmpty(), captions?.language, dash(id, formats, details.lengthSeconds, sounds.usual(youtube.dubbed())) { format ->
        servers(format.url!!).withIndex().joinToString("") { (i, host) ->
            val url = format.url.on(host).replace("&", "&amp;")
            """<BaseURL serviceLocation="$host" dvb:priority="${i + 1}">$url</BaseURL>"""
        }
    }, formats.associate { it.nameIn(id) to (it.averageBitrate ?: it.bitrate) }, sounds, hls, overHls, visitor, servers, formats, youtube, id, stream)
}

/** YouTube marks none in its answer. */
internal fun short(width: Int?, height: Int?, seconds: Long) = width != null && height != null && width <= height && seconds in 1..180

/** Of several sounds the player takes the [usual] one by itself, and another by its label. */
internal fun dash(id: String, formats: List<Format>, seconds: Long, usual: Sound?, addresses: (Format) -> String) = buildString {
    append("""<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" xmlns:dvb="urn:dvb:dash:dash-extensions:2014-1" """)
    append("""type="static" mediaPresentationDuration="PT${seconds}S" minBufferTime="PT1S"><Period>""")
    formats.groupBy { it.mimeType.substringBefore('.') to it.audioTrack?.id }.values.forEach { set ->
        append("""<AdaptationSet mimeType="${set[0].mimeType.substringBefore(';')}">""")
        set[0].audioTrack?.let {
            append("<Label>${labelOf(id, it.id)}</Label>")
            if (it.id != usual?.id) append("""<Role schemeIdUri="urn:mpeg:dash:role:2011" value="dub"/>""")
        }
        set.forEach { format ->
            append("""<Representation id="${format.nameIn(id)}" codecs="${format.codecs}" bandwidth="${format.bitrate}"""")
            format.width?.let { append(""" width="$it" height="${format.height}" frameRate="${format.fps}"""") }
            format.audioSampleRate?.let { append(""" audioSamplingRate="$it"""") }
            append('>')
            append(addresses(format))
            append("""<SegmentBase indexRange="${format.indexRange}"><Initialization range="${format.initRange}"/></SegmentBase>""")
            append("</Representation>")
        }
        append("</AdaptationSet>")
    }
    append("</Period></MPD>")
}

/** By which the player finds a sound. That of the next video is another one, even in the same language. */
fun labelOf(video: String, sound: String) = "$video $sound"

/** Without HDR, and each sound named by its ID: the player knows nothing else of it. */
fun playable(playlist: String): String {
    val lines = playlist.lines()
    return lines.filterIndexed { i, line -> !HDR_PICTURE.containsMatchIn(line) && !HDR_PICTURE.containsMatchIn(lines.getOrElse(i - 1) { "" }) }.joinToString("\n") { line ->
        SOUND_ID.find(line)?.let { line.replace(NAME, Regex.escapeReplacement("""NAME="${it.groupValues[1]}"""")) } ?: line
    }
}

private val HDR_PICTURE = Regex("^#EXT-X-STREAM-INF:.*VIDEO-RANGE=(PQ|HLG)")
private val SOUND_ID = Regex("""^#EXT-X-MEDIA:.*YT-EXT-AUDIO-CONTENT-ID="([^"]+)"""")
private val NAME = Regex("""(?<=[:,])NAME="[^"]*"""")

/**
 * The assigned server can be unreachable. `mn` lists the servers that hold the file, and every one
 * after the first answers under the number in `fvip`.
 */
private fun servers(url: String): List<String> {
    val host = URI(url).host
    val query = queryOf(url)
    val servers = query["mn"].orEmpty().split(',').drop(1)
    val number = query["fvip"] ?: return listOf(host)
    return listOf(host) + servers.map { "rr$number---$it.googlevideo.com" }
}

internal fun queryOf(url: String) =
    URI(url).rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }

internal fun String.on(host: String) = replaceFirst(URI(this).host, host)

/** The same for every address of a stream, and every answer names new ones. */
fun streamOf(url: String): String {
    val query = queryOf(url)
    return listOf("itag", "lmt", "xtags").joinToString(" ") { "$it=${query[it]}" }
}

@Serializable
private class Votes(val dislikes: Long)

@Serializable
private class VisitorResponse(val responseContext: Context) {
    @Serializable
    class Context(val visitorData: String)
}

@Serializable
private class PlayerResponse(
    val playabilityStatus: Status,
    val videoDetails: Details? = null,
    val streamingData: Streams? = null,
    val storyboards: Storyboards? = null,
    val captions: Captions? = null,
) {
    @Serializable
    class Status(val status: String, val reason: String? = null, val liveStreamability: JsonObject? = null)

    @Serializable
    class Details(
        val title: String,
        val author: String,
        val channelId: String,
        val lengthSeconds: Long,
        val isLive: Boolean = false,
        val isLiveDvrEnabled: Boolean = false,
        val isPostLiveDvr: Boolean = false,
        val isUpcoming: Boolean = false,
        val thumbnail: Thumbnails = Thumbnails(),
    )

    @Serializable
    class Streams(val adaptiveFormats: List<Format> = emptyList(), val hlsManifestUrl: String? = null)

    @Serializable
    class Storyboards(val playerStoryboardSpecRenderer: Spec? = null)

    @Serializable
    class Spec(val spec: String? = null)
}

@Serializable
internal class Format(
    val itag: Int,
    val mimeType: String,
    val bitrate: Int = 0,
    val averageBitrate: Int? = null,
    val url: String? = null,
    val initRange: Range? = null,
    val indexRange: Range? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val qualityLabel: String? = null,
    val audioSampleRate: Int? = null,
    val audioTrack: AudioTrack? = null,
    val isDrc: Boolean = false,
    val colorInfo: Color? = null,
) {
    val codecs get() = mimeType.substringAfter("codecs=\"").substringBefore('"')
    val codec get() = codecs.substringBefore('.').replace("vp09", "vp9")

    /** What YouTube calls it, which for a wide video is more than its height. */
    val quality get() = qualityLabel?.takeWhile(Char::isDigit)?.toIntOrNull() ?: minOf(width ?: 0, height ?: 0)
    val size get() = queryOf(url!!)["clen"]?.toLongOrNull()

    /** The player knows a stream by nothing else. */
    fun nameIn(video: String) = listOfNotNull(video, itag, width?.let { quality }, audioTrack?.id).joinToString(" ")

    val isHdr get() = colorInfo?.transferCharacteristics in HDR

    @Serializable
    class Range(val start: Long, val end: Long) {
        override fun toString() = "$start-$end"
    }

    @Serializable
    class AudioTrack(val id: String, val displayName: String, val audioIsDefault: Boolean = false)

    @Serializable
    class Color(val transferCharacteristics: String? = null)
}

private val HDR = setOf("COLOR_TRANSFER_CHARACTERISTICS_SMPTEST2084", "COLOR_TRANSFER_CHARACTERISTICS_ARIB_STD_B67")
