package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import io.github.redshark_dev.remora.youtube.Facts
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

val LocalTitles = staticCompositionLocalOf<Titles> { error("No titles") }

/** What a channel called its video, where YouTube only sends a translation. */
@Entity(tableName = "title")
class Title(@PrimaryKey val video: String, val title: String)

/** The feed of the start page is there before the other titles are. */
const val NAME_IN_FEED = "UPDATE suggestion SET title = :title WHERE id = :video"

/** Keeps the last 5,000: each one learned takes the highest number. */
const val FORGET_TITLES = "DELETE FROM title WHERE rowid <= (SELECT max(rowid) FROM title) - 5000"

@Dao
interface StoredTitles {
    @Query("SELECT * FROM title")
    fun all(): List<Title>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun add(title: Title)

    @Query(NAME_IN_FEED)
    fun inFeed(video: String, title: String)

    @Query(FORGET_TITLES)
    fun forget()

    @Transaction
    fun learn(title: Title) {
        add(title)
        inFeed(title.video, title.title)
    }

    @Transaction
    fun latest(): List<Title> {
        forget()
        return all()
    }
}

/** Loads what a list shows of videos that came as an ID only, and the original titles of those on the screen. It keeps both. */
class Titles(private val app: Remora) {
    private val scope = MainScope()

    /** Nothing follows a change: no title turns into another one while somebody looks. */
    private val originals = ConcurrentHashMap<String, String>()

    /** Those that are gone, until the app restarts. */
    private val nameless = ConcurrentHashMap.newKeySet<String>()
    private var refused = false
    private val asking = Semaphore(4)
    private val loading = scope.launch(storage) { app.storage.titles().latest().forEach { originals.putIfAbsent(it.video, it.title) } }

    private val translated get() = app.settings[Switch.TranslatedTitles]

    fun original(video: String) = if (translated) null else originals[video]

    fun named(video: Kept) = if (video.title.isEmpty()) video else original(video.video)?.let { video.copy(title = it) } ?: video

    fun learn(video: String, title: String) {
        if (translated || originals.put(video, title) == title) return
        scope.launch(storage) { app.storage.titles().learn(Title(video, title)) }
    }

    /** For a row with a title that YouTube may have translated. */
    @Composable
    fun Ask(video: String) {
        val translated = translated
        LaunchedEffect(video, translated) { if (!translated) ask(video) }
    }

    private suspend fun ask(video: String) {
        delay(FLYING_BY)
        loading.join()
        asking.withPermit {
            if (refused || originals.containsKey(video) || video in nameless) return
            try {
                val title = coroutineScope { request { app.youtube.title(video) } }
                if (title == null) nameless += video else learn(video, title)
            } catch (e: Refused) {
                refused = e.code == 403 || e.code == 429
            } catch (_: IOException) {
                // The row asks again the next time it is on the screen.
            } catch (_: IllegalArgumentException) {
                nameless += video
            }
        }
    }

    /** Null for a video that is gone. */
    private val known = mutableStateMapOf<String, Facts?>()

    @Composable
    fun shown(video: Kept): SearchResult {
        if (video.title.isNotEmpty()) {
            Ask(video.video)
            return remember(video.video) { named(video).title }.let { video.copy(title = it) }.result()
        }
        if (video.video !in known) return video.result()
        val facts = known[video.video] ?: return video.copy(title = stringResource(R.string.video_gone)).result()
        return video.told(facts).result()
    }

    suspend fun load(videos: List<String>) {
        val failed = coroutineScope {
            videos.filter { it !in known }.map { video ->
                async {
                    try {
                        known[video] = request { app.youtube.facts(video) }
                        null
                    } catch (_: IOException) {
                        video
                    } catch (_: IllegalArgumentException) {
                        video
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val facts = videos.mapNotNull { video -> known[video]?.let { video to it } }.toMap()
        if (facts.isNotEmpty()) {
            facts.forEach { (video, it) -> learn(video, it.title) }
            app.lists.write { tell(facts) }
            app.playback.change(app.playback.queue.told(facts))
        }
        if (failed.isNotEmpty()) app.playback.message.value = Message(app.getString(R.string.loading_failed), { scope.launch { load(failed) } })
    }
}

/** Rows that leave the screen sooner ask nothing. */
private val FLYING_BY = 300.milliseconds

/** For the rows of [list] on the screen. [untitled] has the videos without a title by the keys of their rows. */
@Composable
fun LoadTitles(list: LazyGridState, untitled: Map<out Any, String>) {
    if (untitled.isEmpty()) return
    val titles = LocalTitles.current
    val now by rememberUpdatedState(untitled)
    LaunchedEffect(list) { snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { now[it.key] } }.collect(titles::load) }
}
