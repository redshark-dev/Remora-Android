package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.http.HttpEngine
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.ext.SdkExtensions
import androidx.core.content.edit
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.intercept.Interceptor
import coil3.network.NetworkFetcher
import coil3.request.allowHardware
import coil3.size.pxOrElse
import io.github.redshark_dev.remora.youtube.Memory
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.File
import java.net.URL
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlinx.coroutines.asCoroutineDispatcher

class Remora : Application(), SingletonImageLoader.Factory {
    @SuppressLint("NewApi")
    private val engine = lazy { HttpEngine.Builder(this).setEnableBrotli(true).build() }

    /** Asks before it reads [engine]: where the class is missing, a null in there crashes, too. */
    val http get() = if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 7) engine.value else null
    val youtube by lazy { YouTube(country = settings::country, memory = KeptVisitor(this), dubbed = ::dubbed, translated = { settings[Switch.TranslatedTitles] }, original = { titles.original(it) }, connect = ::connect) }

    /** The language of the phone, if it goes before the original sound of a video. */
    fun dubbed() = if (settings[Switch.DubbedAudio]) resources.configuration.locales[0] else null

    /** Whether the app never ran before. Known once [storage] is. */
    private var first = false
    val storage by lazy {
        first = !getDatabasePath("remora.db").exists()
        openStorage("remora.db")
    }
    val crashes by lazy { Crashes(File(filesDir, "crash")) }
    val backup by lazy { Backup(this) }
    val shorts by lazy { Shorts(settings) { storage.shorts().all() } }
    val lists by lazy { MyLists(shorts, { titles.named(it) }) { storage.library() } }
    val titles by lazy { Titles(this) }
    val watched by lazy { Watched { storage } }
    val searches by lazy { Searches(settings) { storage.searches() } }
    val playback by lazy { Playback(this) }
    val settings by lazy { LiveSettings { storage.settings() } }
    val updates by lazy { Updates(this, settings, ::connect) { playback.message.value = it } }
    val downloads by lazy { Downloads(this, ::connect) }
    val exports by lazy { Exports(this) }
    val bells by lazy { Bells(this) }
    val reminders by lazy { Reminders(this) }
    /** A page waits for all of its sources, so one that hangs is given up early. */
    val suggestions by lazy { Suggestions(YouTube(5_000, settings::country, translated = { settings[Switch.TranslatedTitles] }, original = { titles.original(it) }, connect = ::connect), storage.preferences(), storage.history()) }

    val home by lazy { Home(settings, { storage.feed() }, { storage.preferences() }, { first }, shorts::hides) { suggestions.page(it).videos } }

    fun news() = News(youtube, storage.subscriptions(), storage.posts(), shorts, watched::hidden)

    fun openStorage(name: String) = Room.databaseBuilder(this, Storage::class.java, name).addMigrations(tellsShorts).build()

    override fun onCreate() {
        super.onCreate()
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val cause = error.root()
                val report = Report(BuildConfig.VERSION_NAME, Build.VERSION.RELEASE, Build.MODEL, Steps.words(), cause.told(), cause.places())
                crashes.keep(report, starting = SystemClock.uptimeMillis() - Process.getStartUptimeMillis() < START_MS)
            } catch (_: Throwable) {
                // Android still has to end the app.
            }
            android?.uncaughtException(thread, error)
        }
        Steps.add(Step.AppStarted)
        if (!crashes.atStart()) load()
    }

    fun load() {
        thread { http }
        settings.load()
        shorts.load()
        home.load()
        bells.load()
        reminders.load()
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(NetworkFetcher.Factory({ ImageClient(::connect) }))
            add(Interceptor { if (it.size.width.pxOrElse { SMALL } < SMALL) it.withRequest(it.request.newBuilder().allowHardware(false).build()).proceed() else it.proceed() })
        }
        .decoderCoroutineContext(decoding.asCoroutineDispatcher())
        .build()

    /** The A71 has 2 fast cores. At the usual priority, decoding takes them from the threads that draw. */
    private val decoding = Executors.newFixedThreadPool(4) {
        Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            it.run()
        }
    }

    @SuppressLint("NewApi")
    private fun connect(url: URL) = http?.openConnection(url) ?: url.openConnection()
}

/** Apart from the settings, because a backup or another device must not take it along. */
private class KeptVisitor(app: Application) : Memory {
    private val file by lazy { app.getSharedPreferences("visitor", Context.MODE_PRIVATE) }
    override var visitor
        get() = file.getString("id", null)
        set(value) = file.edit { putString("id", value) }
}

/** Whoever has less time cannot reach the notice about the crash. */
private const val START_MS = 10_000

/** In pixels. A buffer of the GPU for each picture costs more than such a small one is worth. */
private const val SMALL = 200
