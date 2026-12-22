package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.net.http.HttpEngine
import android.os.Build
import android.os.IBinder
import android.os.ext.SdkExtensions
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.HttpEngineDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import io.github.redshark_dev.remora.youtube.Unplayable
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.YouTube
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class Playback(private val app: Application) : Player.Listener {
    var id by mutableStateOf<String?>(null)
        private set
    var video by mutableStateOf<Video?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var visible = false
        set(value) {
            field = value
            loadVideoWhileVisible()
        }

    private val scope = MainScope()
    private val http =
        if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 7) HttpEngine.Builder(app).setEnableBrotli(true).build() else null
    private val httpThreads = Executors.newCachedThreadPool()

    @SuppressLint("NewApi")
    private val youtube = YouTube { http?.openConnection(it) ?: it.openConnection() }

    @SuppressLint("NewApi")
    private val streams = DashMediaSource.Factory(
        if (http != null) {
            HttpEngineDataSource.Factory(http, httpThreads).setUserAgent(YouTube.USER_AGENT).setConnectionTimeoutMs(CONNECT_TIMEOUT_MS)
        } else {
            DefaultHttpDataSource.Factory().setUserAgent(YouTube.USER_AGENT).setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
        },
    ).setLoadErrorHandlingPolicy(StreamErrors)

    val player = ExoPlayer.Builder(app)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private val service = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var loading: Job? = null
    private var refusedAt = -1L

    init {
        player.addListener(this)
        scope.launch(Dispatchers.IO) {
            try {
                youtube.visitor()
            } catch (_: IOException) {
                // The first video asks again and reports the error.
            }
        }
    }

    fun open(id: String) {
        close()
        this.id = id
        // Bound, not started: a video that finishes loading after the app was left must not start a service.
        app.bindService(Intent(app, PlaybackService::class.java), service, Context.BIND_AUTO_CREATE)
        player.playWhenReady = true
        load(id, 0)
    }

    fun close() {
        loading?.cancel()
        id = null
        video = null
        error = null
        refusedAt = -1
        player.stop()
        player.clearMediaItems()
    }

    fun retry() {
        id?.let { load(it, player.currentPosition) }
    }

    private fun load(id: String, position: Long) {
        error = null
        loading?.cancel()
        loading = scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { youtube.video(id) }
                val manifest = DashManifestParser().parse(Uri.EMPTY, loaded.dash.byteInputStream())
                video = loaded
                val metadata = MediaMetadata.Builder()
                    .setTitle(loaded.title)
                    .setArtist(loaded.author)
                    .setArtworkUri(loaded.thumbnail?.let(Uri::parse))
                    .build()
                val item = MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
                player.setMediaSource(streams.createMediaSource(manifest, item), position)
                player.prepare()
            } catch (e: Unplayable) {
                error = e.message
            } catch (_: IOException) {
                error = app.getString(R.string.no_connection)
            }
        }
    }

    private fun loadVideoWhileVisible() {
        if (!visible && !player.isPlaying) return
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !visible).build()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = loadVideoWhileVisible()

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
            load(id, position)
        } else {
            this.error = app.getString(
                if (error.errorCode in 2000..2999) R.string.no_connection else R.string.playback_failed,
            )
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
    }
}
