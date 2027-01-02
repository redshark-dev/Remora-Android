package io.github.redshark_dev.remora

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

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
    val short: Boolean = false,
    /** It started by itself, and nobody has touched the phone since. */
    @ColumnInfo(defaultValue = "0") val alone: Boolean = false,
) {
    val share get() = share(place, seconds, watched)
}

/** Where a video was left. It counts as [watched] if any of its openings does. */
class Left(val video: String, val place: Long, val seconds: Long, val watched: Boolean) {
    val share get() = share(place, seconds, watched)
}

private fun share(place: Long, seconds: Long, watched: Boolean) = if (watched) 1f else share(place, seconds).toFloat()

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
    val alone: Boolean = false,
)

@Dao
interface History {
    @Query(
        "SELECT video, title, max(channel) AS channel, name, seconds, thumbnail, max(published) AS published, max(opened) AS opened, sum(played) AS played, max(watched) AS watched, max(reminded) AS reminded, min(alone) AS alone, " +
            "(SELECT list FROM kept WHERE kept.video = history.video AND list IN ('Liked', 'Disliked') AND NOT gone) AS thumb FROM history GROUP BY video",
    )
    fun seen(): List<Seen>

    @Query("UPDATE history SET reminded = :now WHERE video = :video")
    fun remind(video: String, now: Long)

    @Query("SELECT * FROM history WHERE id = :id")
    fun opening(id: String): Opening?

    @Query(
        "SELECT video, place, seconds, (SELECT max(watched) FROM history AS other WHERE other.video = history.video) AS watched " +
            "FROM history WHERE video IN (:videos) GROUP BY video HAVING max(opened)",
    )
    fun left(videos: Collection<String>): Flow<List<Left>>

    @Query("SELECT DISTINCT video FROM history WHERE watched")
    fun watched(): List<String>

    @Query("SELECT DISTINCT video FROM history")
    fun opened(): List<String>

    /** When a video of a [channel] was last opened of which somebody saw half, without the opening [id]. */
    @Query("SELECT max(opened) FROM history WHERE channel = :channel AND id != :id AND NOT alone AND seconds > 0 AND played >= seconds * 500")
    fun halfSeen(channel: String, id: String): Long?

    /** The ID of the channel of a [video], as far as this device knows it. */
    @Query("SELECT coalesce((SELECT max(channel) FROM history WHERE video = :video), (SELECT channel FROM new_video WHERE video = :video))")
    fun channel(video: String): String?

    /** Without its place, the video starts at the beginning again. */
    @Query("UPDATE history SET watched = 0, place = 0 WHERE video = :video AND watched")
    fun unwatch(video: String)

    @Query("DELETE FROM history WHERE id = :id")
    fun remove(id: String)

    @Query("DELETE FROM history")
    fun clear()

    @Transaction
    fun remove(ids: List<String>) = ids.forEach(::remove)

    @RawQuery([Opening::class])
    fun openings(query: RoomRawQuery): Flow<List<Opening>>

    /** The latest first, those with every word of the [query] in their title or the name of their channel, without Shorts to [hide] them. */
    fun openings(query: String, limit: Int, hide: Boolean): Flow<List<Opening>> {
        val words = query.split(' ').filter(String::isNotEmpty)
        val found = words.joinToString("") { " AND title || ' ' || name LIKE ? ESCAPE '\\'" }
        val shown = if (hide) " AND video NOT IN ($SHORTS)" else ""
        return openings(RoomRawQuery("SELECT * FROM history WHERE 1$found$shown ORDER BY opened DESC, id LIMIT $limit") { statement ->
            words.forEachIndexed { index, word -> statement.bindText(index + 1, containing(word)) }
        })
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(opening: Opening)

    /** Does nothing if the row was removed meanwhile. [more] is what ran since the last time. */
    @Query("UPDATE history SET place = :place, played = played + :more, watched = watched OR :watched, alone = alone AND :alone, published = coalesce(published, :published) WHERE id = :id")
    fun reach(id: String, place: Long, more: Long, watched: Boolean, alone: Boolean, published: Long?)
}

/** For LIKE, where % and _ stand for others. */
fun containing(word: String) = "%${word.replace(Regex("""[\\%_]"""), """\\$0""")}%"

@Entity(tableName = "setting")
class Setting(@PrimaryKey val name: String, val value: String)

/** Stored by its name once somebody changes it. */
enum class Switch(val initially: Boolean) {
    GoOn(true),
    OfferOther(true),
    Autoplay(false),
    PauseHistory(false),
    HideWatched(true),
    SmallWindow(true),
    Glow(false),
    OnlyOnce(false),
    HideShorts(false),
    ShowDislikes(true),
    ShowComments(true),
    SuggestWhileTyping(true),
    RememberSearches(true),
    UpdateByItself(true),
    SponsorBlock(false),
    LengthWithoutParts(true),
    AskEveryTime(false),
    OnlyOnWifi(true),
    CaptionsToo(true),
    CaptionsOn(false),
    TellVideos(true),
    TellShorts(false),
    AllChannels(false),
    LockInFullscreen(false),
    DubbedAudio(false),
    ZoomWithTwoFingers(false),
    TranslatedTitles(false),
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

    @Query("DELETE FROM setting")
    fun clear()

    @Transaction
    fun replace(settings: List<Setting>) {
        clear()
        settings.forEach(::put)
    }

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
