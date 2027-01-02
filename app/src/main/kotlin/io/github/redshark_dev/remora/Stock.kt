package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** What this device or a file holds. Only an own backup has [settings]. */
data class Stock(
    val subscriptions: List<Subscription> = emptyList(),
    val history: List<Opening> = emptyList(),
    val preferences: List<Preference> = emptyList(),
    val words: List<Word> = emptyList(),
    val lists: List<OwnList> = emptyList(),
    val kept: List<Kept> = emptyList(),
    val playlists: List<KeptPlaylist> = emptyList(),
    val posts: List<PostTap> = emptyList(),
    val skipped: List<Skipped> = emptyList(),
    val shared: List<SharedVideo> = emptyList(),
    val shown: List<ShownVideo> = emptyList(),
    val settings: Map<String, String>? = null,
)

/** What the import page offers to take. The history brings what was learned, said, shared or shown and the skipped time, the lists what was tapped on posts. What subscribing and saving taught comes with the channels and videos. */
enum class Part(@param:StringRes val label: Int) {
    Subscriptions(R.string.subscriptions),
    History(R.string.history),
    Lists(R.string.lists),
    Settings(R.string.settings),
}

fun Stock.only(parts: Set<Part>): Stock {
    fun <T> List<T>.of(part: Part) = if (part in parts) this else emptyList()
    return Stock(
        subscriptions.of(Part.Subscriptions),
        history.of(Part.History),
        preferences.of(Part.History),
        words.of(Part.History),
        lists.of(Part.Lists),
        kept.of(Part.Lists),
        playlists.of(Part.Lists),
        posts.of(Part.Lists),
        skipped.of(Part.History),
        shared.of(Part.History),
        shown.of(Part.History),
        settings.takeIf { Part.Settings in parts },
    )
}

/** Channels, videos or lists. A list also counts for a video on it. */
fun Stock.count(part: Part) = when (part) {
    Part.Subscriptions -> subscriptions.size
    Part.History -> history.distinctBy(Opening::video).size
    Part.Lists -> (lists.map(OwnList::id) - Shelf.Saved.name + kept.map(Kept::list) + playlists.map(KeptPlaylist::id)).distinct().size
    Part.Settings -> settings?.size ?: 0
}

/** What the [old] one lacks. Settings replace, so they are new as a whole. */
fun Stock.newTo(old: Stock) = Stock(
    subscriptions.newTo(old.subscriptions, Subscription::channel),
    history.newTo(old.history, Opening::id),
    preferences.newTo(old.preferences, Preference::channel),
    words.newTo(old.words, Word::text),
    lists.newTo(old.lists, OwnList::id),
    kept.newTo(old.kept) { it.video to if (it.list == Shelf.Disliked.name) Shelf.Liked.name else it.list },
    playlists.newTo(old.playlists, KeptPlaylist::id),
    posts.newTo(old.posts, PostTap::post),
    skipped.newTo(old.skipped, Skipped::year),
    shared.newTo(old.shared, SharedVideo::video),
    shown.newTo(old.shown, ShownVideo::video),
    settings.takeIf { it != old.settings },
)

private fun <T, K> List<T>.newTo(old: List<T>, key: (T) -> K): List<T> {
    val known = old.mapTo(HashSet(), key)
    return filter { key(it) !in known }
}

/** Without what is only kept to bring it back. */
@Dao
interface Stocks {
    /** Never loaded, so the new videos do not wait for the time of another device. A bell starts now, so an old backup does not tell all since then. */
    @Query("SELECT channel, name, since, 0 AS loaded, picture, left_at, CASE WHEN bell IS NOT NULL THEN CAST(strftime('%s', 'now') AS INTEGER) * 1000 END AS bell, taught, rung FROM subscription WHERE left_at IS NULL")
    fun subscriptions(): List<Subscription>

    @Query("SELECT * FROM history")
    fun history(): List<Opening>

    @Query("SELECT * FROM preference")
    fun preferences(): List<Preference>

    @Query("SELECT * FROM word")
    fun words(): List<Word>

    @Query("SELECT * FROM own_list WHERE NOT gone AND id != '$DOWNLOADS'")
    fun lists(): List<OwnList>

    @Query("SELECT * FROM kept WHERE NOT gone AND list != '$DOWNLOADS' AND list NOT IN (SELECT id FROM own_list WHERE gone)")
    fun kept(): List<Kept>

    @Query("SELECT * FROM kept_playlist WHERE NOT gone")
    fun playlists(): List<KeptPlaylist>

    @Query("SELECT * FROM post_tap")
    fun posts(): List<PostTap>

    @Query("SELECT * FROM skipped WHERE time > 0")
    fun skipped(): List<Skipped>

    @Query("SELECT * FROM shared_video")
    fun shared(): List<SharedVideo>

    @Query("SELECT * FROM shown")
    fun shown(): List<ShownVideo>

    @Query("SELECT * FROM setting")
    fun settings(): List<Setting>

    fun all() = Stock(subscriptions(), history(), preferences(), words(), lists(), kept(), playlists(), posts(), skipped(), shared(), shown(), settings().associate { it.name to it.value })

    /** Takes the place of rows that are only kept to bring them back. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun add(subscriptions: List<Subscription>, history: List<Opening>, preferences: List<Preference>, words: List<Word>, lists: List<OwnList>, kept: List<Kept>, playlists: List<KeptPlaylist>, posts: List<PostTap>, skipped: List<Skipped>, shared: List<SharedVideo>, shown: List<ShownVideo>)

    fun add(stock: Stock) = stock.run { add(subscriptions, history, preferences, words, lists, kept, playlists, posts, skipped, shared, shown) }

    @Delete
    fun remove(subscriptions: List<Subscription>, history: List<Opening>, preferences: List<Preference>, words: List<Word>, lists: List<OwnList>, kept: List<Kept>, playlists: List<KeptPlaylist>, posts: List<PostTap>, skipped: List<Skipped>, shared: List<SharedVideo>, shown: List<ShownVideo>)

    fun remove(stock: Stock) = stock.run { remove(subscriptions, history, preferences, words, lists, kept, playlists, posts, skipped, shared, shown) }
}
