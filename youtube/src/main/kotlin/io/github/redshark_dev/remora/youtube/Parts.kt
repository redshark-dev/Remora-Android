package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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
    override fun toString() = runs.joinToString("") { it.text }

    @Serializable
    class Run(val text: String)
}

/** The objects of this name at any depth, but not those inside one another. */
internal fun JsonElement.all(name: String): Sequence<JsonObject> = when (this) {
    is JsonObject -> (this[name] as? JsonObject)?.let { sequenceOf(it) } ?: values.asSequence().flatMap { it.all(name) }
    is JsonArray -> asSequence().flatMap { it.all(name) }
    else -> emptySequence()
}

internal fun JsonElement.find(name: String) = all(name).firstOrNull()
