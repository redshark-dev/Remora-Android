package io.github.redshark_dev.remora.youtube

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

@Serializable
internal class Thumbnails(private val thumbnails: List<Thumbnail> = emptyList()) {
    val smallest get() = thumbnails.minByOrNull { it.width }?.url
    val largest get() = thumbnails.maxByOrNull { it.width }?.url

    fun atLeast(width: Int) = thumbnails.filter { it.width >= width }.minByOrNull { it.width }?.url ?: largest

    @Serializable
    class Thumbnail(val url: String, val width: Int = 0)
}

@Serializable
internal class Text(private val runs: List<Run> = emptyList()) {
    /** The first one it links to. */
    val channel get() = runs.firstNotNullOfOrNull { it.navigationEndpoint?.browseEndpoint?.browseId }

    override fun toString() = runs.joinToString("") { it.text }

    @Serializable
    class Run(val text: String = "", val navigationEndpoint: Target? = null)

    @Serializable
    class Target(val browseEndpoint: Browse? = null)

    @Serializable
    class Browse(val browseId: String)
}

private val exact = Regex("(\\d[\\d,]*)(.*)")

/** "1,16,88,122 views" becomes "11M views": what YouTube shortens by itself depends on the kind of English. */
internal fun shortened(count: String): String? {
    val (number, word) = exact.matchEntire(count)?.destructured ?: return null
    val digits = number.replace(",", "")
    val thousands = (digits.length - 1) / 3
    val whole = digits.dropLast(3 * thousands)
    val tenth = digits.getOrNull(1)?.takeIf { thousands > 0 && whole.length == 1 && it != '0' }
    return whole + tenth?.let { ".$it" }.orEmpty() + listOf("", "K", "M", "B")[thousands] + word
}

private val aroundAge = Regex("^(Streamed|Started streaming|Premiered) (on )?| ago\\b")

internal fun ageOf(text: String) = text.replace(aroundAge, "")

/** YouTube writes "LIVE" and "Live now". */
internal fun lengthOf(badge: String) = if (badge.startsWith("live", ignoreCase = true)) "Live" else badge

/** Stands instead of the length of a video that has yet to start. */
const val UPCOMING = "Upcoming"

private val announced = DateTimeFormatter.ofPattern("['Premieres ']['Scheduled for ']M/d/yy, h:mm a", Locale.US)

/** In milliseconds since 1970, from "Premieres 12/31/26, 8:00 PM" as the web client in UTC gets it. */
internal fun startOf(text: String) = try {
    LocalDateTime.parse(text.replace('\u202f', ' '), announced).toInstant(ZoneOffset.UTC).toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}

/** When a video that does not play yet will, in milliseconds since 1970. */
internal val JsonElement.scheduled get() = find("liveStreamOfflineSlateRenderer")?.text("scheduledStartTime")?.toLong()?.times(1_000)

private val viewers = Regex(".*\\b(views?|watching|waiting)", RegexOption.IGNORE_CASE)

internal fun countsViews(text: String) = viewers.matches(text)

/** The objects of this name at any depth, but not those inside one another. */
internal fun JsonElement.all(name: String): Sequence<JsonObject> = when (this) {
    is JsonObject -> (this[name] as? JsonObject)?.let { sequenceOf(it) } ?: values.asSequence().flatMap { it.all(name) }
    is JsonArray -> asSequence().flatMap { it.all(name) }
    else -> emptySequence()
}

internal fun JsonElement.find(name: String) = all(name).firstOrNull()

internal fun JsonElement.text(name: String) = (this as? JsonObject)?.get(name)?.jsonPrimitive?.content

internal fun JsonObject.words(name: String) = this[name]?.let(::wordsIn)

internal fun wordsIn(text: JsonElement) = text.text("simpleText") ?: json.decodeFromJsonElement<Text>(text).toString()

internal val JsonElement.token get() = find("continuationCommand")?.let { it.text("token") ?: it.find("continuationCommand")?.text("token") }

/** The token for what follows. */
internal val JsonElement.next get() = (find("continuationItemRenderer") ?: find("continuationItemViewModel"))?.token

/** Enough for a small picture, a quarter of the data. */
internal val JsonElement.image
    get() = find("image")?.let { it.find("image") ?: it }?.get("sources")?.let { Thumbnails(json.decodeFromJsonElement(it)).smallest }
