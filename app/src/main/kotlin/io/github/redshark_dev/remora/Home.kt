package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** A video on the start page. [since] tells when its feed began. */
@Entity(tableName = "suggestion")
data class Suggestion(@PrimaryKey val place: Int, @Embedded val video: SearchResult, val since: Long)

@Dao
interface StoredFeed {
    @Query("SELECT * FROM suggestion ORDER BY place")
    fun all(): List<Suggestion>

    @Query("SELECT since FROM suggestion LIMIT 1")
    fun since(): Long?

    @Upsert
    fun add(suggestions: List<Suggestion>)

    @Query("DELETE FROM suggestion")
    fun clear()

    @Transaction
    fun replace(suggestions: List<Suggestion>) {
        clear()
        add(suggestions)
    }

    /** Leaves out what belongs to a feed that was replaced meanwhile. */
    @Transaction
    fun follow(suggestions: List<Suggestion>, since: Long) {
        if (since() == since) add(suggestions)
    }
}

val LocalHome = staticCompositionLocalOf<Home> { error("No start page") }

/** The feed of the start page. [page] gives what follows the videos already shown. */
class Home(
    private val settings: LiveSettings,
    private val table: () -> StoredFeed,
    private val preferences: () -> Preferences,
    private val first: () -> Boolean,
    hides: (SearchResult) -> Boolean,
    private val scope: CoroutineScope = MainScope(),
    private val page: suspend (shown: Set<String>) -> List<SearchResult>,
) {
    private var since = 0L
    private var learned = false
    private var ready: Job? = null
    private var renewing: Job? = null

    /** What was shown since somebody came to the app. */
    private val noticed = mutableSetOf<String>()

    /** Before that the app draws nothing. */
    var known by mutableStateOf(false)
        private set
    val feed = Feed(scope, R.string.loading_failed, { runBlocking { follow() } }, hides)

    /** What a new feed waits for, another one for each try. */
    var loading by mutableStateOf<Any?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Until the user has seen it. */
    var untold by mutableStateOf(false)

    /** Takes the place of [feed] once that moves nothing under the finger. */
    var fresh by mutableStateOf<List<Suggestion>?>(null)
        private set

    /** Until the settings close it can be undone. */
    var forgetting by mutableStateOf(false)

    /** Whether the question what somebody likes takes the place of the page. */
    var asking by mutableStateOf(false)

    fun load() {
        ready = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val stored = withContext(storage) { table().all().also { asking = first() } }
            if (stored.isNotEmpty()) {
                show(stored)
                known = true
            }
            scope.launch {
                preferences().learned().distinctUntilChanged().collect {
                    learned = it
                    if (it) asking = false
                    if (it && feed.all.isEmpty()) renew()
                    known = true
                }
            }
        }
    }

    /** Somebody comes to the app. */
    fun open() {
        noticed.clear()
        scope.launch {
            ready?.join()
            val age = System.currentTimeMillis() - (fresh?.firstOrNull()?.since ?: since)
            if (if (feed.all.isEmpty()) learned else settings[renewal] == Renewal.Always || age !in 0..HOUR) renew()
        }
    }

    fun renew() {
        if (loading != null) return
        loading = Any()
        failed = false
        renewing = scope.launch {
            try {
                val now = System.currentTimeMillis()
                val videos = page(emptySet()).mapIndexed { place, it -> Suggestion(place, it, now) }
                withContext(storage) { table().replace(videos) }
                fresh = videos
                if (feed.all.isEmpty()) swap()
            } catch (_: IOException) {
                failed = true
                untold = true
            }
            loading = null
        }
    }

    fun startOver() {
        renewing?.cancel()
        loading = null
        renew()
    }

    fun swap() {
        fresh?.let(::show)
        fresh = null
    }

    fun forget() {
        if (!forgetting) return
        forgetting = false
        scope.launch {
            withContext(storage) { preferences().forget() }
            startOver()
        }
    }

    fun shared(video: Kept) {
        scope.launch(storage) { preferences().share(video.video, video.channelId ?: return@launch, video.channel, System.currentTimeMillis()) }
    }

    fun noticed(videos: Set<String>) {
        val new = videos - noticed
        if (new.isEmpty()) return
        noticed += new
        val shown = feed.items.filter { it.id in new }
        scope.launch(storage) { preferences().show(shown, System.currentTimeMillis()) }
    }

    fun lingered(video: String) {
        scope.launch(storage) { preferences().linger(video, System.currentTimeMillis()) }
    }

    fun like(words: List<String>) {
        scope.launch {
            val now = System.currentTimeMillis()
            withContext(storage) { preferences().like(words.map { Word(it, now) }) }
            renew()
            asking = false
        }
    }

    private fun show(suggestions: List<Suggestion>) {
        since = suggestions.firstOrNull()?.since ?: 0
        feed.show(suggestions.map { it.video }, "".takeIf { suggestions.isNotEmpty() })
    }

    private suspend fun follow(): Batch<SearchResult> {
        val since = since
        val shown = feed.all
        val videos = page(shown.mapTo(mutableSetOf()) { it.id })
        withContext(storage) { table().follow(videos.mapIndexed { index, it -> Suggestion(shown.size + index, it, since) }, since) }
        return Batch(videos, "".takeIf { videos.isNotEmpty() })
    }
}
