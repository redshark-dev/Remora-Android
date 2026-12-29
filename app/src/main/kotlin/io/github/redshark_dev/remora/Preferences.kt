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

@Dao
interface Preferences {
    @Query("SELECT * FROM preference")
    fun all(): List<Preference>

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

    @Transaction
    fun forget() {
        forgetChannels()
        forgetWords()
    }

    @Upsert
    fun put(preference: Preference)

    @Transaction
    fun learn(channel: String, name: String, good: Double, bad: Double, now: Long) {
        val before = of(channel)?.at(now) ?: Preference(channel, name, 0.0, 0.0, now)
        put(before.copy(name = name, good = (before.good + good).coerceAtLeast(0.0), bad = (before.bad + bad).coerceAtLeast(0.0)))
    }
}

const val LIKE = 1.0
const val DISLIKE = 5.0

fun fade(age: Long) = 0.5.pow(age.coerceAtLeast(0) / (60.0 * DAY))

/** How much of a video ran, 0 if its length is unknown. */
fun share(played: Long, seconds: Long) = if (seconds > 0) (played / (seconds * 1000.0)).coerceAtMost(1.0) else 0.0
