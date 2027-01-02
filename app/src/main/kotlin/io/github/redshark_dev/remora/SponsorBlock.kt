package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import io.github.redshark_dev.remora.youtube.Chapter
import io.github.redshark_dev.remora.youtube.Part
import kotlin.math.abs
import kotlin.math.roundToInt

/** What happens to the parts of a kind. */
enum class Skipping(override val label: Int) : Option {
    Skip(R.string.skip),
    Button(R.string.button),
    Show(R.string.only_show),
    Off(R.string.off),
}

/** What SponsorBlock marks, by its name for it. A [part] stands within a sentence. */
enum class PartKind(val category: String, @param:StringRes val label: Int, @param:StringRes val about: Int, @param:StringRes val part: Int) {
    Sponsor("sponsor", R.string.sponsors, R.string.about_sponsors, R.string.sponsor),
    Own("selfpromo", R.string.own_advertising, R.string.about_own_advertising, R.string.part_own_advertising),
    Reminder("interaction", R.string.reminders, R.string.about_reminders, R.string.reminder),
    Intro("intro", R.string.intro, R.string.about_intro, R.string.part_intro),
    End("outro", R.string.end_cards, R.string.about_end_cards, R.string.part_end_cards),
    Preview("preview", R.string.preview, R.string.about_preview, R.string.part_preview),
    Greeting("hook", R.string.greetings, R.string.about_greetings, R.string.greeting),
    OffTopic("filler", R.string.off_topic, R.string.about_off_topic, R.string.part_off_topic),
    NoMusic("music_offtopic", R.string.no_music, R.string.about_no_music, R.string.part_no_music),
    ;

    val choice = Choice("SponsorBlock$name", Skipping.entries)
}

/** The names of SponsorBlock for what is no part to skip. */
const val HIGHLIGHT = "poi_highlight"
const val CHAPTER = "chapter"

/** What happens to the 1 moment most people look for. It has nothing to skip. */
val highlighting = Choice("SponsorBlockHighlight", Skipping.entries - Skipping.Skip)

/** The value of the highlight that goes with the one of all kinds. */
val Skipping.ofHighlight get() = if (this == Skipping.Skip) Skipping.Button else this

private const val FEWEST_CHAPTERS = 3

/** Those viewers wrote. Like those of a description each one lasts until the next, so fewer than 3 would name what nobody marked. */
fun List<Part>.chapters() = filter { it.category == CHAPTER && it.title.isNotBlank() }
    .sortedBy { it.from }
    .map { Chapter((it.from / 1000f).roundToInt(), it.title) }
    .distinctBy { it.second }
    .takeIf { it.size >= FEWEST_CHAPTERS }.orEmpty()

/** The place [at] on the line, or [mark] if that is within [reach]. */
fun snapped(at: Float, mark: Float?, reach: Float) = if (mark != null && abs(at - mark) <= reach) mark else at

/** Both ends are ms. */
data class Segment(val kind: PartKind, val from: Long, val until: Long) {
    operator fun contains(position: Long) = position in from..<until
}

private const val SHORTEST_MS = 5_000

/** What is skipped at once: parts that overlap are 1, and short ones play. */
fun List<Segment>.joined() = sortedBy { it.from }.fold(emptyList<Segment>()) { parts, next ->
    val last = parts.lastOrNull()
    if (last == null || next.from > last.until) parts + next else parts.dropLast(1) + last.copy(until = maxOf(last.until, next.until))
}.filter { it.until - it.from >= SHORTEST_MS }

/** The part a seek lands in the middle of. At its very start it is still to come, as after a replay, and at the [end] of the video nothing of it is left. */
fun List<Segment>.around(position: Long, end: Long) = find { position in it && position > it.from && position < end }

/** How long the video ran up to [position] without these parts. */
fun List<Segment>.without(position: Long) = position - sumOf { (minOf(position, it.until) - it.from).coerceAtLeast(0) }

/** Where each part has a row of dots, between the pieces of the [line]. A row has room for 1 dot of this [size] at least; what is left of the line beside it is longer than a dot. */
fun rows(parts: List<Pair<Float, Float>>, line: List<Pair<Float, Float>>, size: Float, gap: Float): List<Pair<Float, Float>> {
    val least = size + 2 * gap
    val end = line.last().second
    return parts.sortedBy { it.first }.map { (from, until) ->
        val start = minOf(from, (from + until - least) / 2, end - least).coerceAtLeast(line.first().first)
        val stop = maxOf(until, start + least).coerceAtMost(end)
        val before = line.lastOrNull { it.first <= start - size }
        val after = line.firstOrNull { it.second >= stop + size }
        (before?.second?.coerceAtMost(start) ?: line.first().first) to (after?.first?.coerceAtLeast(stop) ?: end)
    }.fold(emptyList()) { rows, next ->
        val last = rows.lastOrNull()
        if (last == null || next.first - last.second >= size) rows + next else rows.dropLast(1) + (last.first to maxOf(last.second, next.second))
    }
}

/** What the [rows] leave of a piece of the line. */
fun Pair<Float, Float>.beside(rows: List<Pair<Float, Float>>) = rows.fold(listOf(this)) { pieces, (from, until) ->
    pieces.flatMap { (start, end) -> listOf(start to minOf(end, from), maxOf(start, until) to end) }.filter { it.first < it.second }
}

/** The centres of the dots of a row that are [thick] now. How many there are depends on their usual [size], so they stay the same while the line grows. */
fun Pair<Float, Float>.dots(size: Float, gap: Float, thick: Float): List<Float> {
    val length = second - first
    val count = ((length - gap) / (size + gap)).toInt().coerceAtLeast(1)
    val space = (length - count * thick) / (count + 1)
    return List(count) { first + space + thick / 2 + it * (thick + space) }
}

/** What was skipped in a [year], in ms of the videos. */
@Entity(tableName = "skipped")
data class Skipped(@PrimaryKey val year: Int, val time: Long)

@Dao
interface SkippedTime {
    @Query("INSERT INTO skipped (year, time) VALUES (:year, :time) ON CONFLICT (year) DO UPDATE SET time = time + excluded.time")
    fun add(year: Int, time: Long)

    /** The history may have been deleted since the skip. */
    @Query("UPDATE skipped SET time = max(0, time - :time) WHERE year = :year")
    fun takeBack(year: Int, time: Long)

    @Query("DELETE FROM skipped")
    fun clear()
}
