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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Unplayable
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLConnection
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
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
    val quality: Int = QUALITY,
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

/** What loads next, the first that was wanted first. */
fun nextOf(wanted: List<Kept>, rows: Map<String, Download>) =
    wanted.sortedBy(Kept::position).find { (rows[it.video]?.stage ?: Stage.Waiting) == Stage.Waiting }?.video

fun List<Kept>?.has(videos: List<Kept>) = videos.all { video -> orEmpty().any { it.video == video.video } }

fun bytes(size: Long): String {
    val mega = size / 1_000_000.0
    return if (mega < 999.5) "${mega.toLong().coerceAtLeast(1)} MB" else String.format(Locale.ROOT, "%.1f GB", mega / 1_000)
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
    private val connected = MutableStateFlow(false)
    val wifi = connected.asStateFlow()
    private val active = MutableStateFlow<String?>(null)
    val loading = active.asStateFlow()

    /** In bytes, of all that are not done. Changes all the time, so it is only read where it is drawn. */
    val loaded = mutableStateMapOf<String, Long>()

    /** Whether the player needs the network for itself. */
    val yields = MutableStateFlow(false)
    private var watching: Job? = null
    private var running = false

    /** Called once the first frame stands, and by the service. */
    fun look() {
        if (watching != null) return start()
        app.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            WIFI,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    connected.value = true
                }

                override fun onLost(network: Network) {
                    connected.value = false
                }
            },
            Handler(Looper.getMainLooper()),
        )
        watching = scope.launch {
            val library = app.lists.library
            val (stored, begun) = withContext(storage) {
                library.forgetGone(DOWNLOADS)
                val stored = app.storage.downloads().all()
                stored to stored.filter { it.stage != Stage.Done }.associate { it.video to copies.loaded(it.video) }
            }
            loaded += begun
            known.value = stored.associateBy(Download::video)
            library.videos(DOWNLOADS).collect { all ->
                lists.value = all.filterNot(Kept::gone)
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

    private fun put(download: Download) {
        known.value += download.video to download
        scope.launch(storage) { app.storage.downloads().put(download) }
    }

    fun row(id: String) = known.value[id] ?: Download(id)

    /** Loads the videos, or takes them out again once all of them are wanted. */
    fun change(videos: List<Kept>) {
        val list = setOf(DOWNLOADS)
        val all = lists.value.has(videos)
        app.lists.write { change(videos, if (all) emptySet() else list, if (all) list else emptySet(), System.currentTimeMillis()) }
    }

    /** Pauses it, or goes on with it. */
    fun toggle(id: String) {
        val row = row(id)
        put(row.copy(stage = if (row.stage == Stage.Waiting) Stage.Paused else Stage.Waiting, reason = null))
        start()
    }

    private fun start() {
        if (running || nextOf(lists.value ?: return, known.value) == null) return
        val service = ComponentName(app, DownloadService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            app.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(JOB, service).setUserInitiated(true).setRequiredNetwork(WIFI).build())
        } else {
            try {
                app.startForegroundService(Intent().setComponent(service))
            } catch (_: IllegalStateException) {
                // The app has just left the screen. It looks again once it is back.
            }
        }
    }

    /** Goes on until nothing waits. */
    suspend fun run() {
        if (running) return
        running = true
        try {
            look()
            combine(lists.filterNotNull(), known, connected) { wanted, rows, wifi -> nextOf(wanted, rows).let { it.takeIf { wifi } to (it != null) } }
                .distinctUntilChanged()
                .transformWhile { (next, waits) ->
                    emit(next)
                    waits
                }
                .collectLatest { if (it != null) load(it) }
        } finally {
            running = false
        }
    }

    private suspend fun load(id: String) {
        active.value = id
        // From here on there is a row, by which its files are found when it is taken out.
        put(row(id))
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
        val (video, copy) = withContext(Dispatchers.IO) { copies.begin(id, QUALITY) }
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
        const val TRIES = 3
        const val ROOM = 500_000_000L
        val WIFI: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            .build()
    }
}

const val QUALITY = 720
