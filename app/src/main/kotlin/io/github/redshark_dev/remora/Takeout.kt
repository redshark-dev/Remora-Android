package io.github.redshark_dev.remora

import java.io.InputStream
import java.io.Reader
import java.text.Normalizer
import java.text.ParsePosition
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale
import java.util.Scanner
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.days
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence

/**
 * What Google Takeout exports of YouTube, from 1 zip or several. Files, columns and dates are in the language of the
 * account, so every file is known by what it holds. The dates of the history as HTML name no language either:
 * [locales] are tried first, and [zone] counts where the name of theirs says nothing.
 */
class Takeout(private val now: Long, private val zone: ZoneId, private val locales: List<Locale>) {
    private val subscriptions = mutableListOf<Subscription>()
    private val playlists = mutableListOf<Playlist>()

    /** By their file. */
    private val videos = sortedMapOf<String, List<Added>>()
    private val history = mutableListOf<Opening>()

    private class Playlist(val id: String, val title: String, val created: Long?)

    private class Added(val video: String, val at: Long?)

    private class Watch(val video: String, val title: String, val channel: String, val name: String, val time: String) {
        fun opening(at: Long) = Opening("takeout:$video:${at / 1_000}", video, title, channel, name, 0, picture(video), null, at)
    }

    fun read(zip: InputStream) {
        val files = ZipInputStream(zip)
        generateSequence(files::getNextEntry).forEach { entry ->
            val path = Normalizer.normalize(entry.name, Normalizer.Form.NFC).replace('\\', '/')
            // "My Activity" has a folder of that name further down and repeats the history.
            if (path.split('/').dropLast(1).take(2).none { "YouTube" in it }) return@forEach
            when (path.substringAfterLast('.').lowercase()) {
                "csv" -> table(path, files.bufferedReader())
                "json" -> json(files)
                "html" -> html(files)
            }
        }
    }

    /** Null if there was nothing to take. */
    fun stock(): Stock? {
        val lists = lists()
        return Stock(
            subscriptions = subscriptions.distinctBy(Subscription::channel),
            history = history.distinctBy(Opening::id),
            lists = lists.keys.filter { it.id != Shelf.Saved.name },
            kept = lists.values.flatten(),
        ).takeIf { it != Stock() }
    }

    private fun table(path: String, text: Reader) {
        val added = mutableListOf<Added>()
        for (row in rowsIn(text)) when {
            row.size >= 3 && CHANNEL.matches(row[0]) && row[1].endsWith("/channel/${row[0]}") && row[2].isNotBlank() -> subscriptions += Subscription(row[0], row[2], now)
            row.size >= 11 && row[0].startsWith("PL") && row[10].isNotBlank() -> playlists += Playlist(row[0], row[10], row.mapNotNull(::instant).minOrNull())
            row.size == 2 && VIDEO.matches(row[0]) && (row[1].isBlank() || instant(row[1]) != null) -> added += Added(row[0], instant(row[1]))
        }
        if (added.isNotEmpty()) videos[path] = added.distinctBy(Added::video)
    }

    private fun lists(): Map<OwnList, List<Kept>> {
        val named = namesOf(videos.keys, playlists.map(Playlist::title))
        val left = playlists.toMutableList()
        return videos.entries.associate { (path, videos) ->
            val name = named.getValue(path)
            val file = path.substringAfterLast('/').substringBeforeLast('.')
            // An own playlist of that name has a number.
            val saved = letters(name) in WATCH_LATER && !NUMBERED.containsMatchIn(file)
            val playlist = if (saved) null else left.find { it.title == name }?.also(left::remove)
            val id = if (saved) Shelf.Saved.name else "takeout:${playlist?.id ?: file}"
            val kept = videos.mapIndexed { index, it -> Kept(it.video, id, "", "", 0, picture(it.video), it.at ?: playlist?.created ?: now, position = index.toLong()) }
            OwnList(id, name, kept.maxOf(Kept::since)) to kept
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun json(file: InputStream) {
        val watches = try {
            Json.decodeToSequence(file, JsonObject.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).mapNotNull(::watch).toList()
        } catch (_: SerializationException) {
            return
        }
        val titles = watches.distinctBy(Watch::channel).map { it.title.split(' ') }
        val before = shared(titles)
        val after = shared(titles.map { it.drop(before.size).reversed() }).reversed()
        history += watches.mapNotNull { watch ->
            val title = watch.title.removePrefix(before.joinToString("") { "$it " }).removeSuffix(after.joinToString("") { " $it" })
            instant(watch.time)?.let(Watch(watch.video, title, watch.channel, watch.name, watch.time)::opening)
        }
    }

    /** Null for an ad, a search, music and a video that is gone. */
    private fun watch(entry: JsonObject): Watch? {
        val video = watched(entry["titleUrl"].text ?: return null) ?: return null
        val by = (entry["subtitles"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        if ("details" in entry) return null
        return Watch(video, entry["title"].text ?: return null, channel(by["url"].text ?: return null) ?: return null, by["name"].text ?: return null, entry["time"].text ?: return null)
    }

    private fun html(file: InputStream) {
        val entries = Scanner(file, "UTF-8").useDelimiter("<div class=\"outer-cell")
        val watches = entries.asSequence().mapNotNull(::watch).toList()
        entries.ioException()?.let { throw it }
        if (watches.isEmpty()) return
        val dates = datesOf(watches.map { plain(it.time) }) ?: return
        history += watches.mapNotNull { watch -> dates(plain(watch.time))?.let(watch::opening) }
    }

    private fun watch(entry: String): Watch? {
        val cell = CELL.find(entry)?.groupValues?.get(1) ?: return null
        val (video, channel) = LINK.findAll(cell).map { it.groupValues }.toList().takeIf { it.size == 2 } ?: return null
        // An ad has details in a block between those every entry has.
        if (CAPTION.find(entry)?.groupValues?.get(1).orEmpty().split("<b>").drop(1).count { "<a " !in it } > 1) return null
        val time = cell.split("<br>").last(String::isNotBlank)
        return Watch(watched(unescaped(video[1])) ?: return null, unescaped(video[2]), channel(channel[1]) ?: return null, unescaped(channel[2]), unescaped(time))
    }

    /** Reads the dates in the language that fits them: their order in the file shows whether a day was taken for a month. */
    private fun datesOf(times: List<String>): ((String) -> Long?)? {
        val sample = List(minOf(times.size, SAMPLE)) { times[it * times.size / minOf(times.size, SAMPLE)] }
        return (locales.asSequence() + Locale.getAvailableLocales()).mapNotNull(::reader).find { read ->
            val dates = sample.mapNotNull(read)
            dates.size >= sample.size * MOST && dates.zipWithNext().all { (newer, older) -> older <= newer + 1.days.inWholeMilliseconds }
        }
    }

    private fun reader(locale: Locale): ((String) -> Long?)? {
        val format = try {
            val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.MEDIUM, FormatStyle.MEDIUM, IsoChronology.INSTANCE, locale)
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(plain(pattern).replace(PADDED, "$1")).toFormatter(locale)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val zones = mutableMapOf<String, ZoneId>()
        val names = DateTimeFormatter.ofPattern("z", locale)
        return { text ->
            try {
                val end = ParsePosition(0)
                val time = LocalDateTime.from(format.parse(text, end))
                val zone = zones.getOrPut(text.substring(end.index).trim()) {
                    try {
                        names.parse(text.substring(end.index).trim(), ZoneId::from)
                    } catch (_: DateTimeException) {
                        zone
                    }
                }
                time.atZone(zone).toInstant().toEpochMilli()
            } catch (_: DateTimeException) {
                null
            }
        }
    }
}

/** The rows of a CSV file. A quoted field may hold commas, line breaks and doubled quotes. */
fun rowsIn(text: Reader) = sequence {
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var last = 0
    do {
        val next = text.read()
        val char = next.toChar()
        when {
            next == '"'.code -> {
                quoted = !quoted
                if (quoted && last == next) field.append(char)
            }
            next >= 0 && (quoted || char !in ",\r\n\uFEFF") -> field.append(char)
            next < 0 || char in ",\n" -> {
                row += field.toString()
                field.clear()
                if (char != ',') {
                    yield(row)
                    row = mutableListOf()
                }
            }
        }
        last = next
    } while (next >= 0)
}

/**
 * The names of the playlists in [files]. Those stand between words of the language, such as "Music-videos.csv", with
 * signs replaced and the end cut off. What most files have around one of the [titles] are those words.
 */
fun namesOf(files: Collection<String>, titles: List<String>): Map<String, String> {
    val names = files.associateWith { it.substringAfterLast('/').substringBeforeLast('.').replace(NUMBERED, "") }
    val known = titles.map { it to letters(it) }.filter { it.second.isNotEmpty() }
    val (before, after) = names.values.map(::letters).flatMap { file ->
        known.filter { it.second in file }.map { (_, title) -> file.substringBefore(title) to file.substringAfter(title) }
    }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ("" to "videos")
    return names.mapValues { (_, name) ->
        val whole = letters(name)
        if (whole.length <= before.length + after.length || !whole.startsWith(before) || !whole.endsWith(after)) return@mapValues name
        val inner = whole.substring(before.length, whole.length - after.length)
        val own = name.withoutLetters(before.length).reversed().withoutLetters(after.length).reversed()
        known.find { it.second == inner }?.first ?: known.find { inner.length >= CUT && it.second.startsWith(inner) }?.first ?: own
    }
}

private fun String.withoutLetters(count: Int): String {
    if (count == 0) return this
    var left = count
    return dropWhile { left > 0 && (!it.isLetterOrDigit() || left-- > 0) }.trimStart(' ', '-', '_')
}

private fun letters(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC).filter(Char::isLetterOrDigit).map(Char::lowercaseChar).joinToString("")

/** The words that almost all of the [titles] start with, such as "Watched". */
private fun shared(titles: List<List<String>>): List<String> {
    val shared = mutableListOf<String>()
    if (titles.size < 2) return shared
    var left = titles
    while (true) {
        val (word, count) = left.filter { it.size > shared.size + 1 }.groupingBy { it[shared.size] }.eachCount().maxByOrNull { it.value } ?: return shared
        if (count < titles.size * MOST) return shared
        left = left.filter { it.size > shared.size + 1 && it[shared.size] == word }
        shared += word
    }
}

private fun instant(text: String) = try {
    OffsetDateTime.parse(text).toInstant().toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}

/** The only one that old videos have too. */
private fun picture(video: String) = "https://i.ytimg.com/vi/$video/hqdefault.jpg"

private fun watched(link: String) = WATCH.matchEntire(link)?.groupValues?.get(1)

private fun channel(link: String) = link.substringAfter("/channel/", "").takeIf(CHANNEL::matches)

private val JsonElement?.text get() = (this as? JsonPrimitive)?.contentOrNull

private fun unescaped(html: String) = ENTITY.replace(html) {
    when (val name = it.groupValues[1]) {
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos" -> "'"
        "amp" -> "&"
        "nbsp", "emsp" -> " "
        else -> name.removePrefix("#").let { code -> if (code.startsWith("x")) code.drop(1).toIntOrNull(16) else code.toIntOrNull() }?.takeIf(Character::isValidCodePoint)?.let(Character::toString) ?: it.value
    }
}

/** Versions of the language data differ in their spaces and marks, and some languages have digits of their own. */
private fun plain(time: String) = buildString {
    for (char in time) when {
        char.isDigit() -> append(Character.digit(char, 10))
        char.isWhitespace() || char == '\u00A0' || char == '\u202F' -> append(' ')
        char.category != CharCategory.FORMAT -> append(char)
    }
}.trim()

private val CHANNEL = Regex("""UC[\w-]{22}""")
private val VIDEO = Regex("""[\w-]{11}""")
private val WATCH = Regex("""https://www\.youtube\.com/watch\?v=([\w-]{11})(?:&.*)?""")
private val CELL = Regex("""mdl-typography--body-1">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
private val CAPTION = Regex("""mdl-typography--caption">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
private val LINK = Regex("""<a href="([^"]*)">(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
private val ENTITY = Regex("""&(#?\w+);""")
private val NUMBERED = Regex(""" ?\(\d+\)$""")

/** Fields of a date that are filled up with a zero. */
private val PADDED = Regex("""(?<!\p{L})([dMHh])\1(?!\p{L})""")
private val WATCH_LATER = setOf("watchlater", "späteransehen")

/** A name of this many letters may be the start of a longer one. */
private const val CUT = 20
private const val SAMPLE = 50
private const val MOST = 0.9
