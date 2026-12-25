package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.HttpEngineDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import io.github.redshark_dev.remora.youtube.About
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Unplayable
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

internal fun isOffline(code: Int) =
    code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

@OptIn(UnstableApi::class)
class Playback(private val app: Remora) : Player.Listener {
    var id by mutableStateOf<String?>(null)
        private set
    var video by mutableStateOf<Video?>(null)
        private set
    var about by mutableStateOf<About?>(null)
        private set
    var aboutError by mutableStateOf<Message?>(null)
        private set

    /** Times past the end belong to something else. */
    val chapters by derivedStateOf {
        val seconds = video?.seconds ?: 0
        about?.chapters.orEmpty().takeIf { it.lastOrNull()?.let { last -> last.second < seconds } == true }.orEmpty()
    }
    var dislikes by mutableStateOf<String?>(null)
        private set

    /** Unknown until storage has answered. */
    var shelves by mutableStateOf<Set<Shelf>?>(null)
        private set
    private val subscriptions = mutableStateMapOf<String, Boolean>()
    var channel by mutableStateOf<OpenChannel?>(null)
        private set
    var error by mutableStateOf<Message?>(null)
        private set
    private var offline = false

    /** Whether it is the bar above the search instead of the whole screen. */
    var mini by mutableStateOf(false)

    var visible = false
        set(value) {
            field = value
            loadVideoWhileVisible()
        }

    private val scope = MainScope()
    // One at a time, so quick taps are stored in their order.
    private val storage = Dispatchers.IO.limitedParallelism(1)
    private val http = app.http
    private val youtube = app.youtube
    private val httpThreads = Executors.newCachedThreadPool()

    @SuppressLint("NewApi")
    private val streams = if (http != null) {
        HttpEngineDataSource.Factory(http, httpThreads).setUserAgent(YouTube.USER_AGENT).setConnectionTimeoutMs(CONNECT_TIMEOUT_MS)
    } else {
        DefaultHttpDataSource.Factory().setUserAgent(YouTube.USER_AGENT).setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
    }

    private val cache = SimpleCache(File(app.cacheDir, "streams"), LeastRecentlyUsedCacheEvictor(CACHE_BYTES), StandaloneDatabaseProvider(app))

    val player = ExoPlayer.Builder(app)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setLoadControl(DefaultLoadControl.Builder().setBackBuffer(BACK_BUFFER_MS, true).build())
        // While a finger drags, key frames are enough and arrive several times faster.
        .setScrubbingModeParameters(ScrubbingModeParameters.Builder().setFractionalSeekTolerance(1.0, 1.0).build())
        .build()

    private val service = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var loading: Job? = null
    private var loadingAbout: Job? = null
    private var refusedAt = -1L

    init {
        player.addListener(this)
        val back = object : ConnectivityManager.NetworkCallback() {
            private var online = false

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (now && !online && visible && error != null && offline) retry()
                online = now
            }

            override fun onLost(network: Network) {
                online = false
            }
        }
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(back, Handler(Looper.getMainLooper()))
        scope.launch(Dispatchers.IO) {
            // Choosing the formats of the first video would otherwise wait for these lists.
            listOf(MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_H264, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_AAC)
                .forEach { MediaCodecUtil.warmDecoderInfoCache(it, false, false) }
        }
        scope.launch(Dispatchers.IO) {
            try {
                youtube.visitor()
            } catch (_: IOException) {
                // The first video asks again and reports the error.
            }
        }
    }

    fun open(id: String) {
        mini = false
        if (id == this.id && error == null && player.playbackState != Player.STATE_ENDED) {
            player.playWhenReady = true
            return
        }
        close()
        this.id = id
        player.playWhenReady = true
        load(id)
    }

    fun close() {
        loading?.cancel()
        loadingAbout?.cancel()
        id = null
        video = null
        about = null
        aboutError = null
        dislikes = null
        shelves = null
        subscriptions.clear()
        channel = null
        error = null
        refusedAt = -1
        player.stop()
        player.clearMediaItems()
    }

    fun toggle() {
        val ended = player.playbackState == Player.STATE_ENDED
        if (ended) player.seekTo(0)
        player.playWhenReady = ended || !player.playWhenReady
    }

    fun retry() {
        id?.let(::load)
    }

    fun subscribed(channel: String) = subscriptions[channel]

    fun subscribe(channel: String, name: String, on: Boolean) {
        subscriptions[channel] = on
        scope.launch(storage) { app.storage.subscriptions().subscribe(channel, name, on) }
    }

    private suspend fun loadSubscription(channel: String) {
        if (channel !in subscriptions) subscriptions[channel] = withContext(storage) { app.storage.subscriptions().contains(channel) }
    }

    /** The id of the channel at this address, `null` if YouTube does not tell in time. */
    suspend fun channelAt(address: String) = try {
        withTimeoutOrNull(ADDRESS_TIMEOUT_MS) { scope.request { youtube.channelAt(address) } }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun openChannel(id: String, name: String) {
        val known = about.takeIf { id == video?.channel }
        val open = channel?.takeIf { it.id == id }
        if (open == null) channel = OpenChannel(youtube, app.storage.posts(), scope, id, name, known?.avatar, known?.subscribers) else open.reset()
        scope.launch { loadSubscription(id) }
    }

    fun tap(shelf: Shelf) {
        val id = id ?: return
        val video = video ?: return
        val now = shelves?.tapped(shelf) ?: return
        shelves = now
        scope.launch(storage) {
            val since = System.currentTimeMillis()
            app.storage.library().leaveOnly(id, now)
            app.storage.library().add(now.map { Kept(id, it, video.title, video.author, video.seconds, video.thumbnail, since) })
        }
    }

    private fun load(id: String) {
        error = null
        if (about == null) loadAbout()
        loading?.cancel()
        loading = scope.launch(Dispatchers.Main.immediate) {
            try {
                val (loaded, manifest) = withContext(Dispatchers.IO) {
                    val loaded = youtube.video(id)
                    loaded to DashManifestParser().parse(Uri.EMPTY, loaded.dash.byteInputStream())
                }
                video = loaded
                val metadata = MediaMetadata.Builder()
                    .setTitle(loaded.title)
                    .setArtist(loaded.author)
                    .setArtworkUri(loaded.thumbnail?.let(Uri::parse))
                    .build()
                val item = MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
                // Read only now: the finger may have moved on since the last stream was refused.
                val position = if (player.mediaItemCount == 0) 0 else player.currentPosition
                player.setMediaSource(source(id, loaded).createMediaSource(manifest, item), position)
                player.prepare()
                loadSubscription(loaded.channel)
                if (shelves == null) shelves = withContext(storage) { app.storage.library().shelves(id).toSet() }
            } catch (e: Unplayable) {
                offline = false
                error = Message(e.message!!)
            } catch (_: Refused) {
                offline = false
                error = Message(app.getString(R.string.playback_failed))
            } catch (_: IOException) {
                offline = true
                error = Message(app.getString(R.string.no_connection))
            }
        }
    }

    fun loadAbout() {
        val id = id ?: return
        aboutError = null
        loadingAbout?.cancel()
        loadingAbout = scope.launch(Dispatchers.Main.immediate) {
            launch {
                try {
                    val count = withContext(Dispatchers.IO) { youtube.dislikes(id) }
                    dislikes = compact(count)
                } catch (_: IOException) {
                    // The button works without a number.
                } catch (_: SerializationException) {
                }
            }
            try {
                about = withContext(Dispatchers.IO) { youtube.about(id) }
            } catch (_: IOException) {
                aboutError = Message(app.getString(R.string.loading_failed))
            } catch (_: SerializationException) {
                aboutError = Message(app.getString(R.string.loading_failed))
            }
        }
    }

    private fun source(id: String, video: Video) = DashMediaSource.Factory(
        CacheDataSource.Factory()
            .setCache(cache)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            // Every answer names new URLs for the same stream.
            .setCacheKeyFactory { spec -> listOf("itag", "lmt", "xtags").joinToString(" ", id) { "$it=${spec.uri.getQueryParameter(it)}" } }
            .setUpstreamDataSourceFactory(
                ResolvingDataSource.Factory(streams) {
                    it.withUri(it.uri.buildUpon().authority(video.server(it.uri.host!!)).build())
                },
            ),
    ).setLoadErrorHandlingPolicy(StreamErrors)

    private fun loadVideoWhileVisible() {
        if (!visible && !player.isPlaying) return
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !visible).build()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        loadVideoWhileVisible()
        // Bound, not started: a video that finishes loading after the app was left must not start a service.
        // Not earlier: creating the session delays the first picture.
        if (isPlaying) app.bindService(Intent(app, PlaybackService::class.java), service, Context.BIND_AUTO_CREATE)
    }

    override fun onPlayerErrorChanged(error: PlaybackException?) {
        if (error == null) {
            this.error = null
            return
        }
        val position = player.currentPosition
        val refused = generateSequence<Throwable>(error) { it.cause }.any { it is InvalidResponseCodeException && it.responseCode == 403 }
        if (refused) youtube.forgetVisitor()
        val id = id
        if (refused && id != null && position != refusedAt) {
            refusedAt = position
            load(id)
        } else {
            offline = isOffline(error.errorCode)
            this.error = Message(app.getString(if (offline) R.string.no_connection else R.string.playback_failed))
        }
    }

    private object StreamErrors : DefaultLoadErrorHandlingPolicy() {
        override fun isEligibleForFallback(exception: IOException) =
            exception is HttpDataSourceException && !exception.isRefusal

        override fun getRetryDelayMsFor(info: LoadErrorInfo) =
            if (info.exception.isRefusal) C.TIME_UNSET else super.getRetryDelayMsFor(info)

        private val IOException.isRefusal get() = this is InvalidResponseCodeException && responseCode == 403
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3_000
        const val ADDRESS_TIMEOUT_MS = 3_000L
        const val BACK_BUFFER_MS = 30_000
        const val CACHE_BYTES = 512L * 1024 * 1024
    }
}
