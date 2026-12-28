package io.github.redshark_dev.remora.youtube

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
    class Run(val text: String, val navigationEndpoint: Target? = null)

    @Serializable
    class Target(val browseEndpoint: Browse? = null)

    @Serializable
    class Browse(val browseId: String)
}

private val aroundAge = Regex("^(Streamed|Started streaming|Premiered) (on )?| ago\\b")

internal fun ageOf(text: String) = text.replace(aroundAge, "")

/** YouTube writes "LIVE" and "Live now". */
internal fun lengthOf(badge: String) = if (badge.startsWith("live", ignoreCase = true)) "Live" else badge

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

internal fun JsonObject.words(name: String) =
    this[name]?.let { it.text("simpleText") ?: json.decodeFromJsonElement<Text>(it).toString() }

internal val JsonElement.token get() = find("continuationCommand")?.let { it.text("token") ?: it.find("continuationCommand")?.text("token") }

/** The token for what follows. */
internal val JsonElement.next get() = (find("continuationItemRenderer") ?: find("continuationItemViewModel"))?.token

/** Enough for a small picture, a quarter of the data. */
internal val JsonElement.image
    get() = find("image")?.let { it.find("image") ?: it }?.get("sources")?.let { Thumbnails(json.decodeFromJsonElement(it)).smallest }
