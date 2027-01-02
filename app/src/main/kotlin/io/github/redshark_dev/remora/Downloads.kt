package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Order
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.Sort
import io.github.redshark_dev.remora.youtube.Unplayable
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLConnection
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

val LocalDownloads = staticCompositionLocalOf<Downloads> { error("No downloads") }

/** The list of what is downloaded. A video on it that is not gone is wanted, so every way that changes lists also changes the downloads. */
const val DOWNLOADS = "Downloads"

enum class Stage { Waiting, Paused, Failed, Done }

/** How far a video on the list [DOWNLOADS] has come. */
@Entity(tableName = "download")
data class Download(
    @PrimaryKey val video: String,
    val stage: Stage = Stage.Waiting,
    /** 0 until YouTube has told it. */
    val size: Long = 0,
    /** The wanted one, then the one it has. */
    val quality: Int = Copy.SOUND_ONLY,
    /** Why it does not go on. */
    val reason: String? = null,
)

@Dao
interface StoredDownloads {
    @Query("SELECT * FROM download")
    fun all(): List<Download>

    @Upsert
    fun put(download: Download)

    @Query("DELETE FROM download WHERE video = :video")
    fun remove(video: String)
}

/** What the sheet for the quality is about, a single video without a [list]. */
class Asked(val videos: List<Kept>, val list: LoadedList? = null, val name: String? = null)

/** What loads next, the first that was wanted first. */
fun nextOf(wanted: List<Kept>, rows: Map<String, Download>) =
    wanted.sortedBy(Kept::position).find { (rows[it.video]?.stage ?: Stage.Waiting) == Stage.Waiting }?.video

val List<Kept>.ids get() = mapTo(mutableSetOf(), Kept::video)

operator fun List<Kept>.minus(ids: Set<String>) = filterNot { it.video in ids }

fun List<Kept>?.has(videos: List<Kept>) = (videos - orEmpty().ids).isEmpty()

/** Without those that are yet to come or still live. */
fun List<SearchResult>.newest(count: Int) = filter { secondsOf(it.length) > 0 }.take(count)

fun bytes(size: Long): String {
    val mega = size / 1_000_000.0
    return if (mega < 999.5) "${mega.toLong().coerceAtLeast(if (size > 0) 1 else 0)} MB" else String.format(Locale.ROOT, if (mega < 9_950) "%.1f GB" else "%.0f GB", mega / 1_000)
}

/** Loads one video after another into files of the app. Its state is flows, because it also runs without a screen. */
class Downloads(private val app: Remora, connect: (URL) -> URLConnection) {
    private val scope: CoroutineScope = MainScope()
    val copies = Copies(File(app.filesDir, "downloads"), app.youtube, connect)

    /** Unknown until the storage has answered. */
    private val lists = MutableStateFlow<List<Kept>?>(null)
    val wanted = lists.asStateFlow()
    private val known = MutableStateFlow(emptyMap<String, Download>())
    val rows = known.asStateFlow()
    private val obstacle = MutableStateFlow<Int?>(R.string.waits_for_wifi)

    /** What nothing loads without, as a text. Null while there is a network. */
    val waits = obstacle.asStateFlow()
    private val active = MutableStateFlow<String?>(null)
    val loading = active.asStateFlow()

    /** In bytes, of all that are not done. Changes all the time, so it is only read where it is drawn. */
    val loaded = mutableStateMapOf<String, Long>()

    /** Whether the player needs the network for itself. */
    val yields = MutableStateFlow(false)
    private var watching: Job? = null
    private val turn = Mutex()
    private val chosen = mutableMapOf<String, Int>()

    /** What the sheet for the quality is open for. */
    var asked by mutableStateOf<Asked?>(null)

    val whole by lazy { app.lists.library.loadedLists() }

    /** Deletes all of them once the settings close. */
    var clearing by mutableStateOf(false)

    fun clear() {
        if (!clearing) return
        clearing = false
        app.lists.write { empty(DOWNLOADS) }
    }

    /** Called once the first frame stands, and by the service. */
    fun look() {
        if (watching != null) return start()
        watching = scope.launch {
            app.settings.wait()
            val library = app.lists.library
            val (stored, begun) = withContext(storage) {
                library.forgetGone(DOWNLOADS)
                val stored = app.storage.downloads().all()
                stored to stored.filter { it.stage != Stage.Done }.associate { it.video to copies.loaded(it.video) }
            }
            loaded += begun
            known.value = stored.associateBy(Download::video)
            launch {
                snapshotFlow { app.settings[Switch.OnlyOnWifi] }.collectLatest {
                    start(again = true)
                    watch(it)
                }
            }
            launch {
                combine(
                    app.storage.invalidationTracker.createFlow("kept", "own_list", "loaded_list"),
                    snapshotFlow { Triple(app.shorts.on, app.settings[ofEachChannel], app.settings[deleteWatched]) },
                ) { _, _ -> }.conflate().collect { settle() }
            }
            launch {
                combine(whole, snapshotFlow { app.settings[Switch.OnlyOnWifi] }) { lists, onlyOnWifi -> if (lists.any { it.follows && it.title != null }) network(onlyOnWifi) else null }
                    .distinctUntilChanged().collect(::plan)
            }
            library.videos(DOWNLOADS).collect { all ->
                val wanted = all.filterNot(Kept::gone)
                val usual = withContext(storage) { wanted.filter { it.video !in known.value }.associate { it.video to library.qualityOf(it.video) } }
                put(wanted.mapNotNull { rowFor(it.video, usual[it.video]) })
                lists.value = wanted
                for (id in known.value.keys - all.map(Kept::video).toSet()) {
                    active.first { it != id }
                    known.value -= id
                    withContext(storage) {
                        copies.delete(id)
                        app.storage.downloads().remove(id)
                    }
                    loaded -= id
                }
                start()
            }
        }
    }

    private suspend fun settle() {
        val hide = app.shorts.on
        val newest = app.settings[ofEachChannel].count
        val watched = app.settings[deleteWatched]
        val now = System.currentTimeMillis()
        withContext(storage) { app.lists.library.settle(hide, now, newest, watched.start(now)) }
    }

    /** Keeps [waits] up to date. */
    private suspend fun watch(onlyOnWifi: Boolean) {
        val without = if (onlyOnWifi) R.string.waits_for_wifi else R.string.no_connection
        val networks = mutableSetOf<Network>()
        obstacle.value = without
        val back = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networks += network
                obstacle.value = null
            }

            override fun onLost(network: Network) {
                networks -= network
                if (networks.isEmpty()) obstacle.value = without
            }
        }
        val manager = app.getSystemService(ConnectivityManager::class.java)
        manager.registerNetworkCallback(network(onlyOnWifi), back, Handler(Looper.getMainLooper()))
        try {
            awaitCancellation()
        } finally {
            manager.unregisterNetworkCallback(back)
        }
    }

    private fun network(onlyOnWifi: Boolean) = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply {
        if (onlyOnWifi) addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.build()

    /** Null if the one there is stays. */
    private fun rowFor(id: String, usual: Int?): Download? {
        val quality = chosen.remove(id)
        val row = known.value[id] ?: return Download(id, quality = quality ?: usual ?: app.settings[downloadQuality].quality)
        return if (quality == null || quality == row.quality && row.stage == Stage.Done) null else Download(id, quality = quality)
    }

    private fun put(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        known.value += downloads.associateBy(Download::video)
        scope.launch(storage) { downloads.forEach(app.storage.downloads()::put) }
    }

    private fun put(download: Download) = put(listOf(download))

    private fun row(id: String) = known.value[id] ?: Download(id)

    /** Loads the videos, or takes them out again once all of them are wanted. Of a single one it may ask for the quality first. */
    fun change(videos: List<Kept>) {
        val taken = lists.value.has(videos)
        if (!taken && videos.size == 1 && app.settings[Switch.AskEveryTime]) asked = Asked(videos) else write(videos, !taken)
    }

    fun add(video: Kept, quality: Int) {
        chosen[video.video] = quality
        write(listOf(video), true)
    }

    fun load(list: LoadedList, videos: List<Kept>) = app.lists.write { load(list, videos, System.currentTimeMillis()) }

    /** What only the list wanted goes with it. */
    fun unload(list: LoadedList) = app.lists.write { unload(list.id) }

    fun follow(list: String, on: Boolean) = app.lists.write { follow(list, on) }

    private fun write(videos: List<Kept>, on: Boolean) {
        val list = setOf(DOWNLOADS)
        app.lists.write { change(videos, if (on) list else emptySet(), if (on) emptySet() else list, System.currentTimeMillis()) }
    }

    /** What YouTube has of a video, null if it does not tell. */
    suspend fun video(id: String) = try {
        scope.request { app.youtube.video(id) }
    } catch (_: IOException) {
        null
    } catch (_: Unplayable) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** In bytes, of all there is. */
    fun used() = known.value.values.sumOf { if (it.stage == Stage.Done) it.size else loaded[it.video] ?: 0 }

    /** Pauses it, or goes on with it. */
    fun toggle(id: String) {
        val row = known.value[id] ?: return
        put(row.copy(stage = if (row.stage == Stage.Waiting) Stage.Paused else Stage.Waiting, reason = null))
        start()
    }

    /** [again] replaces a job that waits for another network than it should. */
    private fun start(again: Boolean = false) {
        if (!again && turn.isLocked || nextOf(lists.value ?: return, known.value) == null) return
        val service = ComponentName(app, DownloadService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            app.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(JOB, service).setUserInitiated(true).setRequiredNetwork(network(app.settings[Switch.OnlyOnWifi])).build())
        } else {
            try {
                app.startForegroundService(Intent().setComponent(service))
            } catch (_: IllegalStateException) {
                // The app has just left the screen. It looks again once it is back.
            }
        }
    }

    /** Looks for new videos of playlists and channels from time to time, null if there are none to look at. */
    private fun plan(network: NetworkRequest?) {
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (network == null) return jobs.cancel(FIND)
        // Asking anew would start the time over.
        if (jobs.getPendingJob(FIND)?.requiredNetwork == network) return
        jobs.schedule(JobInfo.Builder(FIND, ComponentName(app, FindService::class.java)).setPeriodic(6.hours.inWholeMilliseconds).setRequiredNetwork(network).setPersisted(true).build())
    }

    /** Loads what came onto the playlists and channels. */
    suspend fun find() {
        look()
        app.settings.wait()
        snapshotFlow { app.shorts.hidden }.first { it != null }
        val library = app.lists.library
        val found = whole.first().filter { it.follows && it.title != null }.flatMap {
            try {
                if (it.channel) newest(library, it) else found(library, it)
            } catch (_: IOException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
        }
        settle()
        val stay = withContext(storage) { found.filter { library.contains(it.video, DOWNLOADS) } }
        if (stay.isNotEmpty()) lists.first { it.has(stay) }
        if (!turn.isLocked) run()
    }

    private suspend fun newest(library: Library, channel: LoadedList): List<Kept> {
        val videos = scope.request { app.youtube.channelVideos(channel.id, Order(Sort.Latest)) }.items.newest(app.settings[ofEachChannel].count)
        return withContext(storage) {
            val before = library.keptFor(channel.id).toSet() + app.storage.history().watched()
            val new = videos.filterNot { it.id in before }.map { it.copy(channelId = channel.id).kept(channel.title) }
            library.keep(new, channel.id, System.currentTimeMillis())
            new
        }
    }

    private suspend fun found(library: Library, list: LoadedList): List<Kept> {
        val page = scope.request { app.youtube.playlist(list.id) }
        val videos = page.videos.items.toMutableList()
        // New ones may stand at the end.
        var next = page.videos.next.takeIf { page.count == null || page.count != list.count }
        while (next != null) {
            val token = next
            val more = scope.request { app.youtube.moreOfPlaylist(token) }
            videos += more.items
            next = more.next
        }
        return withContext(storage) {
            val before = library.keptFor(list.id).toSet()
            val new = videos.filterNot { it.id in before || app.shorts.hides(it) }.map { it.kept(page.owner?.name) }.distinctBy(Kept::video)
            library.keep(new, list.id, System.currentTimeMillis())
            library.counted(list.id, page.count)
            new
        }
    }

    /** Goes on until nothing waits. */
    suspend fun run() = turn.withLock {
        look()
        combine(lists.filterNotNull(), known, waits) { wanted, rows, without -> nextOf(wanted, rows).let { it.takeIf { without == null } to (it != null) } }
            .distinctUntilChanged()
            .transformWhile { (next, more) ->
                emit(next)
                more
            }
            .collectLatest { if (it != null) load(it) }
    }

    private suspend fun load(id: String) {
        active.value = id
        var tries = 0
        try {
            while (true) {
                val before = loaded[id] ?: 0
                try {
                    if (complete(id)) put(row(id).copy(stage = Stage.Done)) else put(row(id).copy(stage = Stage.Paused, reason = app.getString(R.string.no_space)))
                    return
                } catch (e: Unplayable) {
                    if (!e.passing || ++tries > TRIES) return fail(id, e.message!!)
                } catch (_: IllegalArgumentException) {
                    return fail(id, app.getString(R.string.loading_failed))
                } catch (e: IOException) {
                    // An interrupted request ends with one, too.
                    currentCoroutineContext().ensureActive()
                    if ((loaded[id] ?: 0) > before) tries = 0
                    if (++tries > TRIES) return fail(id, app.getString(if (e is Refused) R.string.loading_failed else R.string.no_connection))
                }
                delay((1 shl tries).seconds)
            }
        } finally {
            active.value = null
        }
    }

    private fun fail(id: String, reason: String) = put(row(id).copy(stage = Stage.Failed, reason = reason))

    /** False if the space ran out. */
    private suspend fun complete(id: String): Boolean {
        if (!room()) return false
        val captions = app.settings[Switch.CaptionsToo]
        val language = app.settings.languageOr(app.resources.configuration.locales[0])
        val quality = row(id).quality
        val (video, copy) = withContext(Dispatchers.IO) { copies.begin(id, quality, app.settings[Switch.SponsorBlock]) { if (captions) it.captions.usual(language, it.language) else emptyList() } }
        put(row(id).copy(size = copy.size, quality = copy.quality))
        loaded[id] = withContext(Dispatchers.IO) { copies.loaded(id) }
        while (copies.part(video, copy, { yields.first { !it } }) { loaded[id] = (loaded[id] ?: 0) + it }) if (!room()) return false
        return true
    }

    // What Android could clear for this app does not help files that are written as usual.
    @SuppressLint("UsableSpace")
    private suspend fun room() = withContext(Dispatchers.IO) { app.filesDir.usableSpace >= ROOM }

    private companion object {
        const val JOB = 2
        const val FIND = 4
        const val TRIES = 3
        const val ROOM = 500_000_000L
    }
}
