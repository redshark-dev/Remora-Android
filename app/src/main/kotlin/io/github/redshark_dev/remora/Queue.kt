package io.github.redshark_dev.remora

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.redshark_dev.remora.youtube.Facts
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.UPCOMING

enum class Repeat {
    Off, All, One;

    fun next() = entries[(ordinal + 1) % entries.size]
}

/** A video in the queue. The same one may stand there more than once, so [key] tells its places apart. */
@Entity(tableName = "queued")
data class Queued(
    @PrimaryKey val key: Long,
    val video: String,
    val title: String,
    val channel: String,
    val seconds: Long,
    val thumbnail: String?,
    val published: Long?,
    /** When it was queued, or when it left. */
    val since: Long,
    /** Put there on its own, so it outlasts the start of another list. */
    val byHand: Boolean,
    /** False if it left without having played. */
    val played: Boolean = false,
    /** Whether it plays again when everything repeats. */
    val round: Boolean = true,
    val earlier: Boolean = false,
    val position: Int = 0,
    val short: Boolean = false,
    /** As in [Kept]. */
    val channelId: String? = null,
) {
    fun kept() = Kept(video, "", title, channel, seconds, thumbnail, 0, published, short = short, channelId = channelId)

    /** As in [Kept]. */
    val length get() = seconds.takeIf { title.isNotEmpty() }
}

/** What played, plays and comes next. Those in [gone] stay in their place until the queue is closed, but do not play. The videos in [hidden] stay for good, and those in [later] until they have started: the queue passes over them. */
data class Queue(
    val earlier: List<Queued> = emptyList(),
    val current: Queued? = null,
    val waiting: List<Queued> = emptyList(),
    val gone: Set<Long> = emptySet(),
    val repeat: Repeat = Repeat.Off,
    /** Whether it goes on through [earlier] after the current one, which keeps its place there. */
    val replaying: Boolean = false,
    val hidden: Set<String> = emptySet(),
    val later: Set<String> = emptySet(),
) {
    private val staying get() = if (gone.isEmpty()) waiting else waiting.filter { it.key !in gone }
    val coming get() = staying.shown()

    fun List<Queued>.shown() = if (hidden.isEmpty()) this else filter { it.video !in hidden }

    private fun List<Queued>.ready() = shown().let { if (later.isEmpty()) it else it.filter { queued -> queued.video !in later } }

    fun told(facts: Map<String, Facts>): Queue {
        fun Queued.told() = facts[video]?.takeIf { title.isEmpty() }?.let { copy(title = it.title, channel = it.channel, seconds = it.seconds, published = it.published, short = it.short, channelId = it.channelId) } ?: this
        return copy(earlier = earlier.map { it.told() }, current = current?.told(), waiting = waiting.map { it.told() })
    }

    /** Of the current video, -1 if it does not play again. */
    private val place get() = earlier.indexOfFirst { it.key == current?.key }

    private val following get() = if (replaying) earlier.drop(place + 1).ready().firstOrNull() else null

    val next get() = following
        ?: staying.ready().firstOrNull()
        ?: if (repeat == Repeat.All) earlier.ready().firstOrNull { it.round || it.key == current?.key } ?: current else null

    val before get() = if (place < 0) earlier.shown().lastOrNull(Queued::played) else earlier.take(place).shown().lastOrNull()

    /** Right after the current video, or as the current one if there is none. */
    fun next(videos: List<Kept>, now: Long) = with(entries(videos, now, true)) {
        if (current == null) start(first(), drop(1) + waiting) else copy(waiting = this + waiting, replaying = false)
    }

    fun last(videos: List<Kept>, now: Long) = with(entries(videos, now, true)) {
        if (current == null) start(first(), waiting + drop(1)) else copy(waiting = waiting + this)
    }

    /** What was left of the list before leaves, what was queued by hand goes below the new one. */
    fun play(list: List<Kept>, now: Long): Queue {
        val new = entries(list, now, false)
        val left = close(now)
        val (byHand, rest) = left.staying.partition(Queued::byHand)
        val earlier = left.earlier + rest.map { it.copy(since = now) }
        return left.copy(earlier = earlier.map { it.copy(round = false) }, gone = emptySet()).start(new.first(), new.drop(1) + byHand)
    }

    fun playOne(video: Kept, now: Long) = with(close(now)) { start(entries(listOf(video), now, true).single(), waiting) }

    /** More of the list that plays, as it loads. */
    fun append(videos: List<Kept>, now: Long): Queue {
        val new = entries(videos, now, false)
        val at = waiting.indexOfLast { !it.byHand } + 1
        val cleared = waiting.isNotEmpty() && staying.isEmpty()
        return copy(waiting = waiting.take(at) + new + waiting.drop(at), gone = if (cleared) gone + new.map(Queued::key) else gone)
    }

    /**
     * Each video only once, where [before] did not have the new ones yet. The one that plays stays.
     * A new one [moves] an old one to its place, unless the old one has stood there since the list was started.
     */
    fun once(before: Queue, moves: Boolean = true): Queue {
        val known = before.waiting.mapTo(mutableSetOf(), Queued::key)
        val (old, new) = waiting.partition { it.key in known }
        val standing = old.sortedBy { it.key in gone }
        val past = earlier.asReversed()
        val order = listOfNotNull(current) + if (moves) new + standing + past else standing + past.filter(Queued::round) + new + past
        val kept = order.distinctBy(Queued::video).mapTo(mutableSetOf(), Queued::key)
        return copy(earlier = earlier.filter { it.key in kept }, waiting = waiting.filter { it.key in kept })
    }

    /** Null at the end. A video that could not play counts as not [played]. */
    fun advance(now: Long, played: Boolean = current?.played == true): Queue? {
        val left = leave(now, played)
        following?.let { return left.start(it, waiting, true) }
        staying.ready().firstOrNull()?.let { return left.start(it, waiting - it) }
        if (repeat != Repeat.All) return null
        val (round, before) = left.earlier.partition(Queued::round)
        val first = round.ready().firstOrNull() ?: round.find { it.key == current?.key } ?: return null
        return left.copy(earlier = before).start(first, waiting + (round - first))
    }

    /** Goes on because the current video, one of [later], has yet to start. It waits again. Null if nothing else is left. */
    fun postpone(now: Long): Queue? {
        val video = current ?: return null
        val rest = if (place < 0) copy(current = null, waiting = listOf(video.copy(played = false)) + waiting) else this
        return rest.advance(now, played = false)?.takeIf { it.current?.video != video.video }
    }

    /** What autoplay goes on with once nothing is left. A hidden suggestion is not among the [related] videos, so their first one takes its place. */
    fun suggestion(suggested: String?, related: List<SearchResult>): SearchResult? {
        if (suggested == null || next != null || repeat != Repeat.Off) return null
        val running = related.filter { it.length != UPCOMING }
        return running.find { it.id == suggested } ?: running.firstOrNull()
    }

    fun back(): Queue? {
        val before = before ?: return null
        if (place >= 0) return start(before, waiting, true)
        return copy(earlier = earlier - before).start(before, listOfNotNull(current?.copy(played = false)) + waiting)
    }

    fun jump(key: Long, now: Long): Queue? {
        earlier.find { it.key == key }?.let { again ->
            val interrupted = current?.takeIf { place < 0 }?.copy(played = false)
            return start(again, listOfNotNull(interrupted) + waiting, true)
        }
        val to = waiting.find { it.key == key } ?: return null
        return with(close(now)) { start(to, waiting - to) }
    }

    fun move(key: Long, to: Long): Queue {
        val at = waiting.indexOfFirst { it.key == to }
        val moved = waiting.find { it.key == key } ?: return this
        return if (at < 0) this else copy(waiting = (waiting - moved).toMutableList().apply { add(at, moved) })
    }

    fun mark(keys: Collection<Long>, away: Boolean) = copy(gone = if (away) gone + keys else gone - keys.toSet())

    fun raise(keys: Set<Long>) = with(waiting.partition { it.key in keys }) { copy(waiting = first.byHand() + second, replaying = false) }

    fun lower(keys: Set<Long>) = with(waiting.partition { it.key in keys }) { copy(waiting = second + first.byHand()) }

    fun tidy() = copy(waiting = staying, gone = emptySet())

    /** The player is closed. A video that only stood there waits again. */
    fun close(now: Long) =
        if (current?.played == false) copy(current = null, waiting = listOf(current) + waiting) else leave(now)

    /** The app starts: the next video stands ready and has not played yet. */
    fun restored(now: Long, played: Forget, waits: Forget): Queue {
        val kept = close(now).run {
            copy(
                earlier = earlier.filter { played.keeps(it.since, now) },
                waiting = waiting.filter { waits.keeps(it.since, now) },
            )
        }
        val first = kept.coming.firstOrNull() ?: return kept
        return kept.copy(current = first.copy(played = false), waiting = kept.waiting - first)
    }

    fun stored() = (earlier.map { it.copy(earlier = true) } + listOfNotNull(current?.takeIf { place < 0 }?.copy(earlier = current.played)) + staying.map { it.copy(earlier = false) })
        .mapIndexed { at, queued -> queued.copy(position = at) }

    private fun start(video: Queued, waiting: List<Queued>, replaying: Boolean = false) =
        copy(current = video.copy(played = true, round = true), waiting = waiting, gone = gone - video.key, replaying = replaying)

    /** A link leads to a video without a title: until it has loaded there is nothing to show of it. */
    private fun leave(now: Long, played: Boolean = current?.played == true) = copy(
        earlier = if (place < 0) earlier + listOfNotNull(current?.takeIf { it.title.isNotEmpty() }?.copy(since = now, played = played))
        else earlier.map { if (it.key == current?.key) it.copy(played = played, round = true) else it },
        current = null,
        replaying = false,
    )

    private fun List<Queued>.byHand() = map { it.copy(byHand = true) }

    private fun entries(videos: List<Kept>, now: Long, byHand: Boolean): List<Queued> {
        val last = (earlier + waiting + listOfNotNull(current)).maxOfOrNull(Queued::key) ?: 0
        return videos.mapIndexed { at, it ->
            Queued(last + 1 + at, it.video, it.title, it.channel, it.seconds, it.thumbnail, it.published, now, byHand, short = it.short, channelId = it.channelId)
        }
    }
}

/** What [Queue.stored] left behind. */
fun List<Queued>.queue(now: Long, played: Forget, waiting: Forget, hidden: Set<String> = emptySet()) =
    with(partition(Queued::earlier)) { Queue(first, null, second, hidden = hidden) }.restored(now, played, waiting)
