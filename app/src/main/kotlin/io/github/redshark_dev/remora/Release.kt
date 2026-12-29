package io.github.redshark_dev.remora

import kotlin.time.Duration.Companion.days
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A version on GitHub, with the addresses of its files. */
class Release(val version: String, val apk: String, val sums: String, val news: String)

class Change(val icon: String, val name: String, val about: String)

/** Written by hand for each version, in `whats_new.json`. */
class WhatsNew(val version: String, val changes: List<Change>, val fixed: List<String>)

private val video = Regex("""remora-video-(\d+\.\d+\.\d+)\.apk""")

/** Music has its releases in the same place. */
fun newestRelease(json: String) = Json.parseToJsonElement(json).jsonArray.filterNot { it.text("draft").toBoolean() }.mapNotNull { release ->
    val files = release.jsonObject.getValue("assets").jsonArray.associate { it.text("name") to it.text("browser_download_url") }
    val (name, version) = files.keys.firstNotNullOfOrNull(video::matchEntire)?.groupValues ?: return@mapNotNull null
    Release(version, files.getValue(name), files["SHA256SUMS.txt"] ?: return@mapNotNull null, files["whats-new.json"] ?: return@mapNotNull null)
}.reduceOrNull { newest, it -> if (it.version newerThan newest.version) it else newest }

fun whatsNew(json: String) = Json.parseToJsonElement(json).let { news ->
    WhatsNew(
        news.text("version"),
        news.jsonObject["changes"]?.jsonArray.orEmpty().map { Change(it.text("icon"), it.text("name"), it.text("about")) },
        news.jsonObject["fixed"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
    )
}

private fun JsonElement.text(name: String) = jsonObject.getValue(name).jsonPrimitive.content

infix fun String.newerThan(other: String) =
    split('.').zip(other.split('.')) { mine, theirs -> mine.toInt().compareTo(theirs.toInt()) }.find { it != 0 }.let { it != null && it > 0 }

/** In the format of `sha256sum`. */
fun sumOf(file: String, sums: String) = sums.lines().map { it.split(' ', limit = 2) }.find { it.last().drop(1) == file }?.first()?.lowercase()

/** A clock set back must not stop the asking. */
fun askAgain(last: Long, now: Long) = now - last !in 0 until 1.days.inWholeMilliseconds
