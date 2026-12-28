package io.github.redshark_dev.remora

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/** One opening of a video. */
@Entity(tableName = "history", indices = [Index("video", "opened"), Index("opened")])
data class Opening(
    @PrimaryKey val id: String,
    val video: String,
    val title: String,
    /** The ID of the channel. */
    val channel: String,
    val name: String,
    /** 0 if unknown, as for a live video. */
    val seconds: Long,
    val thumbnail: String?,
    /** Only as exact as the age that YouTube tells. */
    val published: Long?,
    val opened: Long,
    /** How far it came, in ms. */
    val place: Long = 0,
    /** How much of the video ran, in ms, without what was jumped over. */
    val played: Long = 0,
    val watched: Boolean = false,
    /** When the start page reminded of it. */
    val reminded: Long? = null,
)

/** Where a video was left. It counts as [watched] if any of its openings does. */
class Left(val place: Long, val watched: Boolean)

/** All openings of a video together. */
data class Seen(
    val video: String,
    val title: String,
    val channel: String,
    val name: String,
    val seconds: Long,
    val thumbnail: String?,
    val published: Long?,
    val opened: Long,
    val played: Long = 0,
    val watched: Boolean = false,
    val reminded: Long? = null,
    val thumb: Shelf? = null,
)

@Dao
interface History {
    @Query(
        "SELECT video, title, channel, name, seconds, thumbnail, max(published) AS published, max(opened) AS opened, sum(played) AS played, max(watched) AS watched, max(reminded) AS reminded, " +
            "(SELECT list FROM kept WHERE kept.video = history.video AND list IN ('Liked', 'Disliked') AND NOT gone) AS thumb FROM history GROUP BY video",
    )
    fun seen(): List<Seen>

    @Query("UPDATE history SET reminded = :now WHERE video = :video")
    fun remind(video: String, now: Long)

    @Query("SELECT * FROM history WHERE id = :id")
    fun opening(id: String): Opening?

    @Query("SELECT place, EXISTS(SELECT 1 FROM history WHERE video = :video AND watched) AS watched FROM history WHERE video = :video ORDER BY opened DESC LIMIT 1")
    fun left(video: String): Left?

    @Insert
    fun add(opening: Opening)

    /** Does nothing if the row was removed meanwhile. [more] is what ran since the last time. */
    @Query("UPDATE history SET place = :place, played = played + :more, watched = watched OR :watched, published = coalesce(published, :published) WHERE id = :id")
    fun reach(id: String, place: Long, more: Long, watched: Boolean, published: Long?)
}

@Entity(tableName = "setting")
class Setting(@PrimaryKey val name: String, val value: String)

/** Stored by its name once somebody changes it. */
enum class Switch(val initially: Boolean) {
    GoOn(true),
    OfferOther(true),
    PauseHistory(false),
    ;

    fun of(stored: String?) = stored?.toBoolean() ?: initially
}

@Dao
interface Settings {
    @Query("SELECT * FROM setting")
    fun all(): List<Setting>

    @Query("SELECT value FROM setting WHERE name = :name")
    fun value(name: String): String?

    @Upsert
    fun put(setting: Setting)

    fun on(switch: Switch) = switch.of(value(switch.name))
}

/** Whether the [place] in ms lies in the last 10 % of the video, at most the last 1:30 min. */
fun watched(place: Long, seconds: Long) = seconds > 0 && place >= seconds * 1000 - minOf(seconds * 100, 90_000)

/** The place a video starts at and the [other] one it offers. */
data class Start(val place: Long, val other: Long? = null)

fun start(left: Left?, goOn: Boolean, offer: Boolean): Start {
    if (left == null || left.watched || left.place < 10_000) return Start(0)
    val (first, other) = if (goOn) left.place to 0L else 0L to left.place
    return Start(first, other.takeIf { offer })
}
