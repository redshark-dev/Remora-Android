package io.github.redshark_dev.remora

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlin.math.pow
import kotlinx.coroutines.flow.Flow

/** What speaks for and against a channel. A video watched in full weighs 1, and all of it halves every 60 days from [since] on. */
@Entity(tableName = "preference")
data class Preference(@PrimaryKey val channel: String, val name: String, val good: Double, val bad: Double, val since: Long) {
    fun at(now: Long) = fade(now - since).let { copy(good = good * it, bad = bad * it, since = now) }
}

/** Something somebody said they like. */
@Entity(tableName = "word")
data class Word(@PrimaryKey val text: String, val since: Long)

/** Only the first time counts. */
@Entity(tableName = "shared_video")
data class SharedVideo(@PrimaryKey val video: String, val channel: String, val name: String, val since: Long)

const val SUBSCRIBED = 2.0
const val TAPPED = 0.5

/** What taps speak for a channel, read from what they changed. So it ends with that, and comes back with it. All own lists count as 1. */
const val TAUGHT = "SELECT channel, name, $SUBSCRIBED AS good, 0.0 AS bad, taught AS since FROM subscription WHERE taught IS NOT NULL AND left_at IS NULL " +
    "UNION ALL SELECT channel, name, $SUBSCRIBED, 0.0, rung FROM subscription WHERE rung IS NOT NULL AND left_at IS NULL " +
    "UNION ALL SELECT channelId, channel, $TAPPED, 0.0, min(since) FROM kept WHERE taught AND NOT gone AND channelId IS NOT NULL AND list NOT IN ('Liked', 'Disliked') " +
    "AND list NOT IN (SELECT id FROM own_list WHERE gone) GROUP BY video, CASE WHEN list IN ('Saved', '$DOWNLOADS') THEN list END " +
    "UNION ALL SELECT channel, name, $TAPPED, 0.0, since FROM shared_video"
const val SHARE = "INSERT OR IGNORE INTO shared_video (video, channel, name, since) SELECT :video, :channel, :name, :now WHERE NOT $PAUSED"

@Dao
interface Preferences {
    @Query("SELECT * FROM preference")
    fun all(): List<Preference>

    @Query(TAUGHT)
    fun taught(): List<Preference>

    @Query(SHARE)
    fun share(video: String, channel: String, name: String, now: Long)

    @Query("SELECT * FROM preference WHERE channel = :channel")
    fun of(channel: String): Preference?

    /** Whether there is anything to make suggestions from. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM preference WHERE good >= 0.5) OR EXISTS(SELECT 1 FROM history WHERE played > 0 OR seconds = 0) " +
            "OR EXISTS(SELECT 1 FROM word) OR EXISTS(SELECT 1 FROM subscription WHERE left_at IS NULL)",
    )
    fun learned(): Flow<Boolean>

    @Query("SELECT * FROM word")
    fun words(): List<Word>

    @Query("SELECT channel FROM subscription WHERE left_at IS NULL")
    fun subscribed(): List<String>

    @Upsert
    fun like(words: List<Word>)

    @Query("DELETE FROM preference")
    fun forgetChannels()

    @Query("DELETE FROM word")
    fun forgetWords()

    @Query("DELETE FROM shared_video")
    fun forgetShared()

    @Query("UPDATE kept SET taught = 0 WHERE taught")
    fun forgetKept()

    @Query("UPDATE subscription SET taught = NULL, rung = NULL")
    fun forgetSubscribed()

    @Transaction
    fun forget() {
        forgetChannels()
        forgetWords()
        forgetShared()
        forgetKept()
        forgetSubscribed()
    }

    @Upsert
    fun put(preference: Preference)

    @Transaction
    fun learn(channel: String, name: String, good: Double, bad: Double, now: Long) {
        val before = of(channel)?.at(now) ?: Preference(channel, name, 0.0, 0.0, now)
        put(before.copy(name = name, good = (before.good + good).coerceAtLeast(0.0), bad = (before.bad + bad).coerceAtLeast(0.0)))
    }
}

/** 1 for each channel, as of [now]. */
fun List<Preference>.together(now: Long) =
    map { it.at(now) }.groupBy(Preference::channel).values.map { same -> same[0].copy(good = same.sumOf(Preference::good), bad = same.sumOf(Preference::bad)) }

const val LIKE = 1.0
const val DISLIKE = 5.0

fun fade(age: Long) = 0.5.pow(age.coerceAtLeast(0) / (60.0 * DAY))

/** How much of a video ran, 0 if its length is unknown. */
fun share(played: Long, seconds: Long) = if (seconds > 0) (played / (seconds * 1000.0)).coerceAtMost(1.0) else 0.0
