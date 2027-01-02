package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.UPCOMING
import io.github.redshark_dev.remora.youtube.YouTube
import io.github.redshark_dev.remora.youtube.thumbnail
import java.io.IOException
import java.util.Random
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.asKotlinRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException

/** What leads to videos. */
sealed interface Source {
    val weight: Double

    /** To those related to it. */
    data class Watched(val video: String, override val weight: Double) : Source

    /** To those related to its newest one. */
    data class Channel(val id: String, override val weight: Double) : Source

    /** To those a search finds. */
    data class Said(val word: String, override val weight: Double) : Source
}

/** A video that [source] leads to, or a new one of a channel watched often. */
class Candidate(val video: SearchResult, val source: Source?, val published: Long = 0)

/** [reminder] is the one of the [videos] that was left unfinished. */
class Suggested(val videos: List<SearchResult>, val reminder: String?)

class Suggestions(private val youtube: YouTube, private val preferences: Preferences, private val history: History, private val random: Random = Random()) {
    // Its own threads: sources that hang must not take the ones a search needs.
    private val threads = Dispatchers.IO.limitedParallelism(8)

    /** The page after the videos already [shown]. Fails only if nothing at all could be loaded. */
    suspend fun page(shown: Set<String>): Suggested = coroutineScope {
        val now = System.currentTimeMillis()
        val passed = shown + withContext(threads) { preferences.tired() }
        val (liked, seen, sources) = withContext(threads) {
            val watched = preferences.all()
            val liked = (watched + preferences.taught()).together(now)
            val seen = history.seen()
            Triple(liked, seen, sources(liked, seen, preferences.words(), preferences.subscribed() - watched.mapTo(mutableSetOf()) { it.channel }, now, random))
        }
        val new = if (shown.isEmpty()) favourites(liked).map { async { load { newOf(it) } } } else emptyList()
        val related = sources.map { async { load { foundBy(it, passed) } } }
        val loaded = (new + related).awaitAll()
        if (loaded.isNotEmpty() && loaded.all { it == null }) throw IOException("No source answered")
        val page = rank(liked, seen, loaded.filterNotNull().flatten(), passed, now, random)
        page.reminder?.let { withContext(storage) { history.remind(it, now) } }
        page
    }

    private suspend fun load(source: () -> List<Candidate>) = runInterruptible(threads) { orNull(source) }

    private fun <T> orNull(load: () -> T) = try {
        load()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SAXException) {
        null
    }

    private fun foundBy(source: Source, shown: Set<String>) = when (source) {
        is Source.Watched -> youtube.related(source.video)
        is Source.Channel -> youtube.uploads(source.id).maxByOrNull { it.published }?.let { youtube.related(it.id) }.orEmpty()
        is Source.Said -> {
            val found = youtube.search(source.word).items
            // Once all of them were shown, 1 of them leads on.
            if (found.any { it.id !in shown }) found else found.randomOrNull(random.asKotlinRandom())?.let { youtube.related(it.id) }.orEmpty()
        }
    }.map { Candidate(it, source) }

    private fun newOf(channel: Preference): List<Candidate> {
        val uploads = youtube.uploads(channel.channel)
        val page = orNull { youtube.channel(channel.channel) }
        return uploads.map {
            val start = page?.let { page -> orNull { youtube.startOf(it, page) } }
            val length = if (start == null) page?.lengths?.get(it.id) else UPCOMING
            val age = if (length == UPCOMING) null else age(System.currentTimeMillis() - it.published)
            val views = page?.views?.get(it.id) ?: it.views?.let(::views)
            Candidate(SearchResult(it.id, it.title, channel.name, views, age, length, thumbnail(it.id), page?.picture, channel.channel, it.short, start), null, it.published)
        }
    }
}

private const val PAGE = 20

/** What is assumed of a channel nobody knows: 1 good video of 3. */
private fun estimate(good: Double, bad: Double) = (1 + good) / (3 + good + bad)

private val Preference.familiar get() = good >= 0.5 && estimate(good, bad) >= 0.25

fun favourites(preferences: List<Preference>) = preferences.filter { it.familiar }.sortedByDescending { it.good }.take(5)

/** An import tells of some videos neither their length nor how much of them ran. */
private val Seen.share get() = if (seconds == 0L && played == 0L) 0.5 else share(played, seconds) * if (alone) ALONE else 1.0

/** 8 at random, those that weigh more more often. All that is [subscribed] to, never watched and not liked for another reason weighs as much as 1 video. */
fun sources(preferences: List<Preference>, seen: List<Seen>, words: List<Word>, subscribed: List<String>, now: Long, random: Random): List<Source> {
    val watched = seen.filter { it.thumb != Shelf.Disliked }.map {
        Source.Watched(it.video, it.share * fade(now - it.opened) * if (it.thumb == Shelf.Liked) 2 else 1)
    }
    val said = words.map { Source.Said(it.text, fade(now - it.since)) }
    val known = seen.mapTo(mutableSetOf()) { it.channel }
    val forgotten = preferences.filter { it.familiar && it.channel !in known }
    val unseen = subscribed - known - forgotten.mapTo(mutableSetOf()) { it.channel }
    val channels = forgotten.map { Source.Channel(it.channel, it.good.coerceAtMost(1.0)) } + unseen.map { Source.Channel(it, 1.0 / unseen.size) }
    return (watched + said + channels).filter { it.weight > 0 }.map { it to ln(1 - random.nextDouble()) / it.weight }.sortedByDescending { it.second }.take(8).map { it.first }
}

/** [preferences] are those of [now]. */
fun rank(preferences: List<Preference>, seen: List<Seen>, candidates: List<Candidate>, shown: Set<String>, now: Long, random: Random): Suggested {
    val channels = preferences.associateBy { it.channel }
    val opened = seen.mapTo(mutableSetOf()) { it.video }
    val open = candidates.filter { it.video.id !in opened && it.video.id !in shown }

    val new = open.filter { it.source == null && now - it.published <= 14 * DAY }
        .sortedWith(compareByDescending<Candidate> { channels[it.video.channelId]?.good ?: 0.0 }.thenByDescending { it.published })
        .distinctBy { it.video.channelId }.take(3).map { it.video }
    val reminder = reminder(seen, shown, now)?.result(now)

    class Choice(val video: SearchResult, val sources: Set<Source>) {
        val channel = video.channelId ?: video.channel ?: video.id
        val preference = channels[video.channelId]
        val drawn = run {
            // Much is known of some channels, yet what a video is related to still has to count.
            val known = preference?.let { it.good + it.bad } ?: 0.0
            val scale = if (known > 10) 10 / known else 1.0
            val good = (preference?.good ?: 0.0) * scale + sources.sumOf { it.weight }
            val bad = (preference?.bad ?: 0.0) * scale
            val estimate = estimate(good, bad)
            estimate + random.nextGaussian() * sqrt(estimate * (1 - estimate) / (4 + good + bad))
        }
    }

    val page = (new + listOfNotNull(reminder)).toMutableList()
    val counts = page.groupingBy { it.channelId }.eachCountTo(mutableMapOf())
    val taken = page.mapTo(mutableSetOf()) { it.id }
    val (familiar, others) = open.filter { it.source != null && it.video.id !in taken }.groupBy { it.video.id }.values
        .map { same -> Choice(same.first().video, same.mapNotNullTo(mutableSetOf()) { it.source }) }
        .sortedByDescending { it.drawn }.partition { it.preference?.familiar == true }
    val turns = listOf(familiar.toMutableList(), others.toMutableList())
    var turn = 0
    var before = emptySet<Source>()
    while (page.size < PAGE) {
        val order = listOf(turns[turn], turns[1 - turn])
        order.forEach { it.removeAll { choice -> counts.getOrDefault(choice.channel, 0) >= 2 } }
        val next = order.firstNotNullOfOrNull { list -> list.find { it.sources.none(before::contains) } } ?: order.firstNotNullOfOrNull { it.firstOrNull() } ?: break
        order.forEach { it.remove(next) }
        page += next.video
        counts.merge(next.channel, 1, Int::plus)
        before = next.sources
        turn = 1 - turn
    }
    return Suggested(page, reminder?.id)
}

private fun reminder(seen: List<Seen>, shown: Set<String>, now: Long): Seen? {
    if (seen.any { it.reminded != null && now - it.reminded < 7 * DAY }) return null
    return seen.filter {
        !it.watched && it.reminded == null && it.thumb != Shelf.Disliked && it.video !in shown && now - it.opened >= 3 * DAY && share(it.played, it.seconds) >= 0.25
    }.maxByOrNull { it.opened }
}

private fun Seen.result(now: Long) =
    SearchResult(video, title, name, null, published?.let { age(now - it) }, clock(seconds * 1_000), thumbnail, channelId = channel)
