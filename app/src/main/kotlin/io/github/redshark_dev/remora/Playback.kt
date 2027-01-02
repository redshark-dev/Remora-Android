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
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.IntSize
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpEngineDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import androidx.media3.exoplayer.upstream.Loader.UnexpectedLoaderException
import androidx.media3.exoplayer.upstream.ParsingLoadable
import io.github.redshark_dev.remora.youtube.About
import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Line
import io.github.redshark_dev.remora.youtube.NotStarted
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.Part
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.Sound
import io.github.redshark_dev.remora.youtube.Track
import io.github.redshark_dev.remora.youtube.Unplayable
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.YouTube
import io.github.redshark_dev.remora.youtube.labelOf
import io.github.redshark_dev.remora.youtube.playable
import io.github.redshark_dev.remora.youtube.sentences
import io.github.redshark_dev.remora.youtube.streamOf
import io.github.redshark_dev.remora.youtube.usual
import java.io.File
import java.io.IOException
import java.io.SequenceInputStream
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun isOffline(code: Int) =
    code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

@OptIn(UnstableApi::class)
internal fun isDamaged(error: Throwable) =
    generateSequence(error) { it.cause }.any { it is ParserException || it is UnexpectedLoaderException }

val LocalPlayback = staticCompositionLocalOf<Playback> { error("No playback") }

@OptIn(UnstableApi::class)
class Playback(private val app: Remora) : Player.Listener {
    var id by mutableStateOf<String?>(null)
        private set
    var video by mutableStateOf<Video?>(null)
        private set
    var about by mutableStateOf<About?>(null)
        private set

    private val opened by derivedStateOf { about?.comments?.let { ofVideo(youtube, it, scope) } }
    val comments get() = if (app.settings[Switch.ShowComments]) opened else null
    private val openedChat by derivedStateOf {
        about?.run { replay?.let { ChatReplay(youtube, it, scope, chosen = comments == null) } ?: liveChat?.let { LiveChat(youtube, it, chosen = comments == null) } }
    }
    val chat get() = openedChat?.takeIf { app.settings[Switch.ShowComments] && (it is ChatReplay || video != null && notStarted == null) }

    /** What the list told that the video was opened from. */
    var views by mutableStateOf<String?>(null)
        private set

    /** Of the channel, if the list knew it. */
    var picture by mutableStateOf<String?>(null)
        private set
    var aboutError by mutableStateOf<Message?>(null)
        private set

    /** What [about] waits for, another one for each try. */
    val asking get() = if (about == null && aboutError == null) loadingAbout ?: this else null

    /** Times past the end belong to something else. */
    val chapters by derivedStateOf {
        val seconds = video?.takeIf { it.stream == null }?.seconds ?: 0
        about?.let { listOf(it.chapters, heeded.chapters(), it.generated) }.orEmpty().find { it.isNotEmpty() && it.last().second < seconds }.orEmpty()
    }

    /** Empty if there is no telling. */
    val dislikes get() = if (app.settings[Switch.ShowDislikes]) counted else ""
    private var counted by mutableStateOf<String?>(null)

    /** What viewers marked, at first as far as a download kept it. */
    private var marked by mutableStateOf(emptyList<Part>())
    private val heeded by derivedStateOf {
        if (app.settings[Switch.SponsorBlock] && video?.let { it.stream == null && it.channel !in app.settings.inFull } == true) marked else emptyList()
    }

    /** The place on the line, unless it is off. */
    val highlight by derivedStateOf {
        val length = (video?.seconds ?: 0) * 1000
        heeded.find { it.category == HIGHLIGHT }?.from?.takeIf { it < length && app.settings[highlighting] != Skipping.Off }
    }

    /** The button for the [highlight]. */
    var jump by mutableStateOf<Offer?>(null)
        private set

    /** The parts the viewer brought back, which play from then on. */
    private var kept by mutableStateOf(emptySet<Segment>())

    /** The part somebody has sought into, as long as it runs. */
    private var staying by mutableStateOf<Segment?>(null)

    /** Of the kinds that are not off. */
    val parts by derivedStateOf {
        heeded.mapNotNull { part -> PartKind.entries.find { it.category == part.category }?.let { Segment(it, part.from, part.until) } }.filter { app.settings[it.kind.choice] != Skipping.Off }
    }
    private val unwanted by derivedStateOf { parts.filter { app.settings[it.kind.choice] == Skipping.Skip }.joined() - kept }
    private val passed by derivedStateOf { unwanted.filter { it != staying } }
    private val offered by derivedStateOf { parts.filter { app.settings[it.kind.choice] == Skipping.Button }.joined() }

    /** The part that runs now and has a button. */
    var skippable by mutableStateOf<Segment?>(null)
        private set

    /** Tells for a while what was skipped. */
    var skip by mutableStateOf<Skip?>(null)
        private set

    /** Unknown until the video has loaded. */
    var listed by mutableStateOf<Listed?>(null)
        private set
    val shelves by derivedStateOf { listed?.lists?.shelves() }
    private val subscriptions = mutableStateMapOf<String, Boolean>()
    var channel by mutableStateOf<OpenChannel?>(null)
        private set
    var error by mutableStateOf<Message?>(null)
        private set
    /** Set while the video that is open has yet to start. */
    var notStarted by mutableStateOf<NotStarted?>(null)
        private set

    /** Whether the player has drawn a picture of the video that is open. */
    val framed get() = scene.framed

    /** Whether a tap on the video asks for it again. */
    val stopped get() = error != null || notStarted != null
    private var offline = false
    val message = mutableStateOf<Message?>(null)

    var queue by mutableStateOf(Queue())
        private set

    /** Fills the screen and plays beside the [queue], whose current video waits for its end. */
    var short by mutableStateOf<Queued?>(null)
        private set
    val current get() = short ?: queue.current

    /** Where a swipe leads from the [short]. */
    private var reel by mutableStateOf<Reel?>(null)
    private var looks by mutableIntStateOf(0)
    val after by derivedStateOf { short?.let { reel?.after(it.video) } }
    val before by derivedStateOf { short?.let { reel?.before(it.video) } }

    /** As far as 3 swipes on lead. */
    private val ahead by derivedStateOf { generateSequence(after) { reel?.after(it.id) }.take(3).map { it.id }.toList() }

    /** Only while a Short is open, or a video that may turn out as one. */
    private var below: Below? = null

    /** Where a video that stands there goes on, if the history does not decide it. */
    private var place: Long? = null

    /** Where the link that was opened wants the video to start. */
    private var linked: Long? = null

    /** Whether more of the list that plays is still loading. */
    var filling by mutableStateOf<Job?>(null)
        private set

    /** Whether a list is loaded to its end before something is done with it. */
    var gathering by mutableStateOf(false)
        private set

    /** Whether the video only stands there, with nothing loaded yet. */
    var standing by mutableStateOf(false)
        private set

    /** Whether the streams of the video are still asked for, so the player has nothing yet. */
    var loading by mutableStateOf(false)
        private set

    var playing by mutableStateOf(false)
        private set

    /** Until the stream ends, even if that is while it plays. */
    var live by mutableStateOf(false)
        private set

    private var chosen by mutableStateOf<Float?>(null)

    /** Holds for this video only, the next one starts with the setting. */
    var speed
        get() = chosen ?: app.settings.speed
        set(speed) {
            chosen = speed
        }

    /** Holds for this video only, `null` follows the settings. It loads once the finger rests, so that passing one costs nothing. */
    var quality by mutableStateOf<Int?>(null)
    private var rested by mutableStateOf<Int?>(null)
    private var tracks by mutableStateOf(Tracks.EMPTY)

    private var heard by mutableStateOf<String?>(null)

    /** What is heard of a video with several. Choosing another holds for this video only, and until then the settings do. */
    val sound by derivedStateOf { video?.sounds?.run { find { it.id == heard } ?: usual(app.dubbed()) } }

    /** Those the phone can play, from the lowest on. */
    val qualities by derivedStateOf { (tracks.streams().map { it.quality } + listOfNotNull(copied) + online?.qualities.orEmpty()).distinct().sorted() }

    /** The quality of the files the video plays from, or goes back to. */
    private var copied by mutableStateOf<Int?>(null)

    /** What YouTube has of a downloaded video, once somebody looks at the qualities. */
    private var online by mutableStateOf<Online?>(null)

    /** Whether a downloaded video streams, because the chosen quality is not the one in its files. */
    private val away by derivedStateOf { copied != null && rested != null && rested != copied }

    /** A download without a picture. */
    val soundOnly by derivedStateOf { !tracks.isEmpty && !tracks.containsType(C.TRACK_TYPE_VIDEO) }

    /** What the chosen quality loads, or the one that plays, together with the sound. */
    val bitsPerSecond by derivedStateOf {
        val rates = video?.rates.orEmpty()
        val chosen = tracks.streams().filter { it.quality == quality }
        val picture = if (quality == null) scene.format else (chosen.find { it.group.isTrackSelected(it.index) } ?: chosen.firstOrNull())?.format
        val sound = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.firstNotNullOfOrNull { group -> (0 until group.length).find(group::isTrackSelected)?.let(group::getTrackFormat) }
        rates[picture?.id]?.plus(rates[sound?.id] ?: 0)
    }

    /** In pixels, of the window of the app or the small one over others. */
    var window by mutableStateOf(IntSize.Zero)
    private var mobile by mutableStateOf(false)
    private var hardware by mutableStateOf(emptySet<String>())
    private val miniSize = app.resources.displayMetrics.density.let { IntSize((MINI_WIDTH * it).toInt(), (MINI_HEIGHT * it).toInt()) }
    private val limit by derivedStateOf {
        val size = if (mini && short == null && !floating) miniSize else window
        Limit(id, rested, app.settings[if (mobile) qualityOnMobile else qualityOnWifi].quality, size.width, size.height)
    }

    /** Holds across videos, until it has stopped one. */
    var sleep by mutableStateOf<Sleep?>(null)

    private var wanted by mutableStateOf<String?>(null)

    /** The captions of this video that are on. Choosing others holds for this video only. */
    val track by derivedStateOf { video?.captions?.find { it.id == wanted } }

    /** Whether somebody chose captions for this video, or none. Until then the settings do. */
    private var picked = false

    /** Those offered at once. */
    val usual by derivedStateOf { video?.run { captions.usual(app.settings.languageOr(app.resources.configuration.locales[0]), language) }.orEmpty() }

    /** What the settings want. The captions of a stream that still runs would end where it was opened. */
    private val preferred by derivedStateOf { usual.firstOrNull()?.takeIf { video?.stream == null } }

    /** The transcript is of this one. With captions off it is the one they would have. */
    val toRead by derivedStateOf { track ?: preferred }

    /** What stands on the video now. */
    var caption by mutableStateOf<String?>(null)
        private set

    /** The last one that was asked for, whether its captions are on or not. */
    var transcript by mutableStateOf<Transcript?>(null)
        private set
    private val lines get() = transcript?.takeIf { it.track.id == wanted }?.lines.orEmpty()
    private var reading: Job? = null

    /** Goes before [speed] while a finger holds the video. */
    var held by mutableStateOf<Float?>(null)

    /** Stands over the video for a while after it has started. */
    var offer by mutableStateOf<Offer?>(null)
        private set

    /** Nobody has touched the phone since a video started by itself. */
    private var alone = false

    private var countdown by mutableStateOf<LongRange?>(null)

    /** Starts by itself after the video that has ended. */
    val following by derivedStateOf {
        countdown?.let { time -> if (app.settings[Switch.Autoplay]) queue.suggestion(about?.suggested, related.items)?.let { Following(it, time) } else null }
    }

    /** Whether something stands over the video that a tap beside it sends away. */
    val asks get() = offer != null || following != null

    private var small by mutableStateOf(false)

    val large get() = id != null && (short != null || !mini)

    /** Whether it is the bar above the search instead of the whole screen. While a [short] is open, what waits below it is. */
    var mini
        get() = small
        set(value) {
            if (value != small && id != null) Steps.add(if (value) Step.PlayerSmall else Step.PlayerLarge)
            small = value
            if (standing && !value) load()
        }

    private var seen by mutableStateOf(false)
    var visible
        get() = seen
        set(value) {
            seen = value
            loadVideoWhileVisible()
            if (value) {
                prefer()
                watch()
            } else follow()
        }

    /** Whether it is in the small window over other apps. */
    var floating by mutableStateOf(false)

    private val scope = MainScope()
    private val http = app.http
    private val youtube = app.youtube
    val related = Feed(scope, R.string.loading_failed, { app.watched.unopened(youtube.moreRelated(it)) }, app.shorts::hides, 3)
    private val httpThreads = Executors.newCachedThreadPool()

    @SuppressLint("NewApi")
    private val streams = if (http != null) {
        HttpEngineDataSource.Factory(http, httpThreads).setUserAgent(YouTube.USER_AGENT).setConnectionTimeoutMs(CONNECT_TIMEOUT_MS)
    } else {
        DefaultHttpDataSource.Factory().setUserAgent(YouTube.USER_AGENT).setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
    }

    /** Until the settings are known everything stays. */
    private val evictor = Evictor { if (app.settings.known) app.settings[forPlayed].bytes else Long.MAX_VALUE }
    private val cache = SimpleCache(File(app.cacheDir, "streams"), evictor, StandaloneDatabaseProvider(app))

    private val control = Loading()

    /** The one that is open, and up to 2 more for the Shorts beside it. */
    val scenes = mutableStateListOf<Scene>()
    var scene by mutableStateOf(newScene())
        private set
    val player get() = scene.player

    /** Only what the finger can move on the screen gets a player of its own. */
    private val sideBySide get() = short != null && visible && !floating

    private var turned = 0L

    private fun newScene() = ExoPlayer.Builder(app, Renderers(app))
        .setName("${scenes.size}")
        .setTrackSelector(DefaultTrackSelector(app, QualitySelection.Factory { limit }))
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setLoadControl(control)
        // While a finger drags, key frames are enough and arrive several times faster.
        .setScrubbingModeParameters(ScrubbingModeParameters.Builder().setFractionalSeekTolerance(1.0, 1.0).build())
        .apply { scenes.firstOrNull()?.let { setPlaybackLooper(it.player.playbackLooper) } }
        .build()
        .let { Scene("${scenes.size}", it, ::failed) }
        .also(scenes::add)

    private val nearShorts = NearShorts(
        scope, ::now, ::spare, { streams(it) }, { id -> scenes.any { it.waiting == id } }, ::ready,
        Beginnings(app, player, control) { limit.copy(video = null, chosen = null) },
    )

    private val service = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var request: Job? = null
    private var loadingAbout by mutableStateOf<Job?>(null)

    /** The start of the next video, already in the player behind the current one. */
    private var upcoming: Upcoming? = null
    private var preparing: Job? = null
    private var visiting: Job? = null
    private var skipped = false

    /** Whether this video was already loaded anew for an error. */
    private var mended = false

    /** Whether the queue brought the video, so that it goes on if this one has yet to start. */
    private var passes = true

    /** What the video offers once it plays. */
    private var other: Long? = null
    private var opening: Recorded? = null

    /** Where the part that runs now began. */
    private var from: Long? = null

    /** Where the video was left. It starts a little before that, and without this it would lose ground each time. */
    private var left = 0L
    /** Done once the stored queue is back. */
    private val restored = Job()
    private var recording: Job? = null
    private var counting: Job? = null
    private var watching: Job? = null

    init {
        control.open = scene.name
        player.addListener(this)
        scope.launch { snapshotFlow { held ?: speed }.collect { speed -> scenes.forEach { it.player.setPlaybackSpeed(speed) } } }
        scope.launch {
            snapshotFlow { if (live && playing) held ?: speed else 1f }.collectLatest { faster ->
                if (faster <= 1) return@collectLatest
                while (behind > 0) delay(CATCH_UP_MS)
                held = null
                speed = 1f
            }
        }
        scope.launch {
            snapshotFlow { quality }.collectLatest {
                if (it != null) delay(REST_MS)
                rested = it
            }
        }
        scope.launch {
            snapshotFlow { limit }.drop(1).collect {
                it.chosen?.let(::offerPlayer)
                // The player loads no more of this video once the next one stands behind it.
                if (upcoming != null && player.currentMediaItemIndex == 0) {
                    upcoming = null
                    player.removeMediaItem(1)
                    prepareNext()
                }
            }
        }
        scope.launch { snapshotFlow { away }.drop(1).collect { if (copied != null && (loading || it == (video?.copy != null))) load() } }
        scope.launch {
            snapshotFlow { app.settings[codec].mime?.takeIf { it in hardware } }.collect { mime ->
                scenes.forEach { it.player.trackSelectionParameters = it.player.trackSelectionParameters.buildUpon().setPreferredVideoMimeType(mime).build() }
            }
        }
        scope.launch {
            snapshotFlow { id?.let { id -> sound?.let { labelOf(id, it.id) } } }.drop(1).collect { label ->
                scenes.forEach { it.player.trackSelectionParameters = it.player.trackSelectionParameters.buildUpon().setPreferredAudioLabels(*listOfNotNull(label).toTypedArray()).build() }
            }
        }
        scope.launch { snapshotFlow { passed to offered }.collect { watch() } }
        scope.launch { snapshotFlow { preferred to app.settings[Switch.CaptionsOn] }.collect { prefer() } }
        scope.launch {
            snapshotFlow { Triple(reel, short?.video, looks) }.collectLatest { (reel, id) ->
                if (id != null) reel?.look(id) { scope.request { youtube.facts(it) }?.short == true }
            }
        }
        scope.launch {
            snapshotFlow { Triple(ahead, before?.id, sideBySide) }.collectLatest { (ahead, before) ->
                if (!sideBySide) scenes.forEach { if (it !== scene) it.clear() }
                nearShorts.load(ahead, before)
            }
        }
        scope.launch {
            snapshotFlow { sleep }.collectLatest {
                prepareNext()
                if (it is Sleep.At) countDown(it)
            }
        }
        scope.launch(Dispatchers.Main.immediate) {
            // Before anything else, or a link that opens the app writes its video over them.
            val rows = withContext(storage) { app.storage.queue().all() }
            val hidden = app.shorts.changes.first()
            val stored = rows.queue(now(), app.settings[forgetPlayed], app.settings[forgetWaiting], hidden)
            val opened = queue.current
            change(if (opened == null) stored else stored.adding { playOne(opened.kept(), now()) })
            below = below?.copy(queue = stored, added = queue)
            if (opened == null && short == null) stand()
            restored.complete()
            app.shorts.changes.collect { change(queue.copy(hidden = it)) }
        }
        val back = object : ConnectivityManager.NetworkCallback() {
            private var online = false

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (now && !online && visible && error != null && offline) retry()
                online = now
                mobile = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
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
            hardware = Codec.entries.mapNotNull { it.mime }.filter { mime -> MediaCodecUtil.getDecoderInfos(mime, false, false).any { it.hardwareAccelerated } }.toSet()
        }
        scope.launch(Dispatchers.IO) {
            try {
                youtube.warmUp()
            } catch (_: IOException) {
                // The first video asks again and reports the error.
            }
        }
    }

    /** Plays 1 video, the queue goes on after it. A Short leaves the queue alone, and a swipe goes through the [reel], or the channel without one. With [at] it starts exactly there. */
    fun open(video: SearchResult, reel: Reel? = null, at: Long? = null) {
        if (video.id != id || video.short && short == null) {
            val below = below()
            val given = {
                views = video.views
                picture = video.picture
                linked = at
                this.below = below.copy(added = queue)
            }
            if (video.short) {
                small = true
                play(queue, short = beside(queue.playOne(video.kept(null), now())), reel = reel, given = given)
            } else {
                mini = false
                play(queue.adding { playOne(video.kept(null), now()) }, reel = reel, given = given)
            }
            return
        }
        if (at != null) if (player.mediaItemCount == 0) linked = at else if (at < (this.video?.seconds ?: 0) * 1_000) player.seekTo(at)
        if (short == null) mini = false
        if (stopped) return retry()
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.playWhenReady = true
    }

    /** No key of the queue is negative. */
    private fun beside(queue: Queue) = queue.current?.copy(key = -now())

    private fun below(): Below {
        val known = below
        if (short != null && known != null) return known.copy(queue = queue)
        val place = if (standing) place else maxOf(player.currentPosition, left).takeUnless { player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED || player.isCurrentMediaItemLive }
        return Below(queue, queue, place, chosen, quality, heard, track.takeIf { picked }, picked, views, picture, opening)
    }

    /** Only the answer of YouTube tells what a link leads to. */
    private fun settle(loaded: Video) {
        val below = below ?: return
        if (short != null) return
        if (!loaded.short || queue != below.added) {
            this.below = null
            return
        }
        short = beside(queue)
        small = true
        change(below.queue)
    }

    /** Plays a list from its first video, seen [views] times. What [rest] still has to load is added as it comes. */
    fun play(list: List<Kept>, rest: Feed<SearchResult>? = null, views: String? = null) {
        if (list.isEmpty()) return
        filling?.cancel()
        mini = false
        play(queue.adding { play(list, now()) })
        this.views = views
        if (rest == null || rest.rest == Feed.Rest.End) return
        val known = rest.all.size
        filling = scope.launch {
            reporting { rest.follow(known) { more -> change(queue.adding(moves = false) { append(more.map { it.kept(null) }, now()) }) } }
            if (filling == coroutineContext[Job]) filling = null
        }
    }

    fun queueNext(videos: List<Kept>) = enqueue(videos) { next(it, now()) }

    /** Starts nothing, because it is asked for from outside the app. */
    suspend fun queueQuietly(video: Kept) {
        restored.join()
        change(queue.adding { next(listOf(video), now()) })
        if (id == null) stand()
    }

    /** Shows what the queue is at, ready to be played. */
    private fun stand() {
        id = queue.current?.video ?: return
        mini = true
        standing = true
    }

    fun queueLast(videos: List<Kept>) = enqueue(videos) { last(it, now()) }

    private fun enqueue(videos: List<Kept>, add: Queue.(List<Kept>) -> Queue) {
        if (videos.isEmpty()) return
        val now = queue.adding { add(videos) }
        if (id == null) {
            mini = true
            play(now)
        } else {
            change(now)
            if (short == null && player.playbackState == Player.STATE_ENDED) goOn()
        }
    }

    private fun Queue.adding(moves: Boolean = true, add: Queue.() -> Queue) = add().let { if (app.settings[Switch.OnlyOnce]) it.once(this, moves) else it }

    /** With every video of the list, also those that have yet to load. */
    fun withAll(videos: List<Kept>, rest: Feed<SearchResult>, use: (List<Kept>) -> Unit) = gather(use) {
        addAll(videos)
        rest.follow(rest.all.size) { more -> addAll(more.map { it.kept(null) }) }
    }

    fun withLists(lists: List<VideoList>, use: (List<Kept>) -> Unit) = gather(use) {
        for (list in lists) when (list) {
            is OwnList -> addAll(app.lists.videos(list.id).first().filterNot(Kept::gone))
            is KeptPlaylist -> {
                val first = scope.request { youtube.playlist(list.id).videos }
                addAll(first.items.filterNot(app.shorts::hides).map { it.kept(null) })
                follow(first.next) { more -> addAll(more.map { it.kept(null) }) }
            }
        }
    }

    private fun gather(use: (List<Kept>) -> Unit, collect: suspend MutableList<Kept>.() -> Unit) {
        if (gathering) return
        gathering = true
        scope.launch {
            reporting { use(buildList { collect() }) }
            gathering = false
        }
    }

    private suspend fun reporting(load: suspend () -> Unit) = try {
        load()
    } catch (_: IOException) {
        message.value = Message(app.getString(R.string.loading_failed))
    } catch (_: IllegalArgumentException) {
        message.value = Message(app.getString(R.string.loading_failed))
    }

    private suspend fun Feed<SearchResult>.follow(known: Int, each: (List<SearchResult>) -> Unit) {
        val state = snapshotFlow { rest }.first { it !is Feed.Rest.Loading }
        each(all.drop(known).filterNot(app.shorts::hides))
        if (state is Feed.Rest.Failed) throw IOException()
        follow((state as? Feed.Rest.More)?.token, each)
    }

    private suspend fun follow(token: String?, each: (List<SearchResult>) -> Unit) {
        var next = token
        while (next != null) {
            val batch = scope.request { youtube.moreOfPlaylist(next!!) }
            each(batch.items.filterNot(app.shorts::hides))
            next = batch.next
        }
    }

    fun jump(key: Long) = queue.jump(key, now())?.let(::play)

    fun next() {
        if (short != null) return turn(after)
        if (upcoming == null) return goOn()
        player.seekToNextMediaItem()
        player.playWhenReady = true
    }

    fun previous() {
        if (short != null) turn(before) else queue.back()?.let(::play)
    }

    private fun turn(to: SearchResult?) {
        if (to != null) open(to, reel)
        else if (reel?.failed == true) message.value = Message(app.getString(R.string.loading_failed), { looks++ })
    }

    private fun reelOf(short: Queued, loaded: Video) = Reel(
        short.video,
        listOf(short.kept().result()),
        Feed(scope, R.string.loading_failed, youtube::moreOfChannel, app.shorts::hides).apply { start { youtube.channelShorts(loaded.channel) } },
    ) { it.copy(channel = loaded.author, channelId = loaded.channel) }

    /** Changes what waits, but not what plays. */
    fun change(now: Queue) {
        if (now == queue) return
        val rows = now.stored()
        if (rows != queue.stored()) scope.launch(storage) { app.storage.queue().replace(rows) }
        queue = now
        prepareNext()
    }

    private fun spare() = when {
        stopped -> Spare.Enough
        loading || player.playbackState == Player.STATE_BUFFERING || !framed && !soundOnly || SystemClock.uptimeMillis() - turned < START_MS -> Spare.Nothing
        !player.isLoading || player.totalBufferedDuration >= ENOUGH_MS -> Spare.Enough
        player.totalBufferedDuration < LITTLE_MS -> Spare.Nothing
        else -> Spare.Addresses
    }

    private fun goOn() {
        queue.advance(now())?.let { play(it, passes = true) }
    }

    private fun play(now: Queue, skipping: Boolean = false, passes: Boolean = skipping, short: Queued? = null, reel: Reel? = null, given: () -> Unit = {}) {
        Steps.add(Step.VideoOpened)
        skipped = skipping
        this.passes = passes
        record()
        reset()
        // Before the player is emptied: without anything to play the service would leave the foreground.
        loading = true
        val swiped = sideBySide && short != null
        this.short = short
        this.reel = reel
        if (swiped) turnTo(short.video) else scene.clear()
        below = null
        change(now)
        id = current?.video
        // A remembered answer is there before load returns.
        given()
        load()
        player.playWhenReady = true
    }

    /** What is open stays where it is, in case the finger comes back. */
    private fun turnTo(short: String) {
        val to = scenes.find { it.waiting == short } ?: free().also(Scene::clear)
        player.pause()
        player.removeListener(this)
        if (framed && player.playerError == null) scene.waiting = id else scene.clear()
        to.player.volume = player.volume
        scene = to
        turned = SystemClock.uptimeMillis()
        control.open = to.name
        player.addListener(this)
        tracks = player.currentTracks
        app.downloads.yields.value = player.isLoading
    }

    private fun free() = scenes.find { it !== scene && (it.waiting == null || it.waiting != after?.id && it.waiting != before?.id) } ?: newScene().also {
        it.player.trackSelectionParameters = player.trackSelectionParameters
        it.player.playbackParameters = player.playbackParameters
    }

    /** Draws the first picture of a Short beside the open one. */
    private fun ready(id: String, source: MediaSource) {
        if (!sideBySide) return
        val scene = free()
        scene.waiting = id
        scene.framed = false
        scene.player.setMediaSource(source, 0)
        scene.player.prepare()
    }

    /** The phone may have too few decoders: the next Short gets that of the one before, which keeps its picture. */
    private fun failed(scene: Scene) {
        val before = scenes.find { it.waiting != null && it !== scene && it.player.playbackState != Player.STATE_IDLE }
        if (scene.waiting != after?.id || before == null) return scene.clear()
        before.player.stop()
        scene.player.prepare()
    }

    /** The video that waits below a Short stays. */
    fun close() {
        Steps.add(Step.PlayerClosed)
        record()
        val waiting = below?.takeIf { short != null && queue.current != null }
        opening = waiting?.opening
        reset()
        short = null
        reel = null
        below = null
        scene.clear()
        id = waiting?.let { queue.current?.video }
        if (waiting != null) {
            player.playWhenReady = false
            standing = true
            place = waiting.place
            chosen = waiting.speed
            quality = waiting.quality
            heard = waiting.heard
            if (waiting.picked) pick(waiting.track)
            views = waiting.views
            picture = waiting.picture
        } else {
            sleep = null
            change(queue.close(now()).tidy())
        }
    }

    private fun reset() {
        request?.cancel()
        loading = false
        loadingAbout?.cancel()
        preparing?.cancel()
        upcoming = null
        nearShorts.release(remember = short != null)
        offer = null
        other = null
        from = null
        left = 0
        mended = false
        place = null
        linked = null
        standing = false
        live = false
        chosen = null
        quality = null
        rested = null
        copied = null
        online = null
        heard = null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
        choose(null)
        reading?.cancel()
        transcript = null
        video = null
        about = null
        picked = false
        related.clear()
        views = null
        picture = null
        aboutError = null
        counted = null
        marked = emptyList()
        jump = null
        kept = emptySet()
        staying = null
        skippable = null
        skip = null
        listed?.forget()
        listed = null
        subscriptions.clear()
        channel = null
        error = null
        notStarted = null
    }

    fun toggle() {
        if (standing) load()
        val ended = player.playbackState == Player.STATE_ENDED
        if (ended) player.seekTo(0)
        player.playWhenReady = ended || !player.playWhenReady
        Steps.add(if (player.playWhenReady) Step.Resumed else Step.Paused)
    }

    fun retry() {
        mended = false
        load()
    }

    /** Removes what is over the limit of the settings and tells how many bytes of played videos are left. */
    suspend fun trim() = withContext(Dispatchers.IO) {
        synchronized(cache) {
            evictor.evict(cache, 0)
            cache.cacheSpace
        }
    }

    fun hear(sound: Sound) {
        heard = sound.id
        Steps.add(Step.SoundChosen)
    }

    /** Holds for this video, whatever the settings say. */
    fun pick(track: Track?) {
        picked = true
        choose(track)
    }

    /** Loads nothing while nobody sees it. */
    private fun prefer() {
        if (visible && !picked) choose(preferred.takeIf { app.settings[Switch.CaptionsOn] })
    }

    private fun choose(track: Track?) {
        if (track?.id == wanted) return
        wanted = track?.id
        caption = null
        if (track == null || id == null) return
        Steps.add(Step.CaptionsChosen)
        read(track)
        watch()
    }

    /** Loads what a [track] says, unless that is there or on its way. */
    fun read(track: Track) {
        val id = id ?: return
        if (transcript?.run { this.track.id == track.id && failed == null } == true) return
        reading?.cancel()
        val asked = Transcript(track)
        transcript = asked
        fun failed(@StringRes reason: Int = R.string.captions_failed) {
            asked.failed = Feed.Rest.Failed(reason) {
                read(track)
                prefer()
            }
            if (wanted != track.id) return
            wanted = null
            message.value = Message(app.getString(reason), { if (this.id == id) choose(track) })
        }
        reading = scope.launch {
            try {
                val lines = scope.request { app.downloads.copies.captions(id)[track.id] ?: youtube.lines(id, track) }
                asked.sentences = withContext(Dispatchers.Default) { lines.sentences() }
                asked.lines = lines
                watch()
            } catch (e: IOException) {
                failed(if (e is Refused && e.throttled) R.string.captions_refused else R.string.captions_failed)
            } catch (_: Unplayable) {
                failed()
            } catch (_: IllegalArgumentException) {
                failed()
            }
        }
    }

    fun subscribed(channel: String) = subscriptions[channel]

    fun subscribe(channel: String, name: String, on: Boolean) {
        subscriptions[channel] = on
        scope.launch(storage) { app.storage.subscriptions().subscribe(channel, name, on) }
    }

    /** The storage has changed below them. */
    fun askSubscriptions() {
        val channels = subscriptions.keys.toList()
        scope.launch { channels.forEach { subscriptions[it] = withContext(storage) { app.storage.subscriptions().contains(it) } } }
    }

    private suspend fun loadSubscription(channel: String) {
        if (channel !in subscriptions) subscriptions[channel] = withContext(storage) { app.storage.subscriptions().contains(channel) }
    }

    /** The id of the channel at this address, `null` if YouTube does not tell in time. */
    suspend fun channelAt(address: String) = channelId { youtube.channelAt(address) }

    private suspend fun channelId(ask: () -> String?) = try {
        withTimeoutOrNull(ADDRESS_TIMEOUT_MS) { scope.request(ask) }
    } catch (_: IOException) {
        null
    } catch (_: Unplayable) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Not every stored video knows the id of its channel, so YouTube may have to tell it. */
    fun visit(video: Kept, open: (Owner) -> Unit) {
        visiting?.cancel()
        visiting = scope.launch {
            val id = video.channelId
                ?: withContext(storage) { app.storage.history().channel(video.video) }?.ifEmpty { null }
                ?: channelId { youtube.video(video.video).channel }
            if (id == null) message.value = Message(app.getString(R.string.loading_failed)) else open(Owner(id, video.channel, null))
        }
    }

    fun openChannel(id: String, name: String) {
        Steps.add(Step.ChannelOpened)
        val known = about.takeIf { id == video?.channel }
        val open = channel?.takeIf { it.id == id }
        if (open == null) channel = OpenChannel(youtube, app.storage.posts(), app.shorts, scope, id, name, known?.avatar, known?.subscribers) else open.reset()
        scope.launch { loadSubscription(id) }
    }

    private fun load(damaged: List<String> = emptyList(), over: Boolean = false) {
        val id = id ?: return
        error = null
        standing = false
        if (about == null) loadAbout()
        request?.cancel()
        loading = true
        request = scope.launch(Dispatchers.Main.immediate) {
            try {
                if (damaged.isNotEmpty()) withContext(Dispatchers.IO) {
                    cache.keys.filter { key -> damaged.any(key::startsWith) }.forEach(cache::removeResource)
                }
                val start = async { place?.let { Start(it) } ?: startOf(id) }
                val (loaded, source) = when {
                    // What failed while it streamed needs a new answer.
                    away -> streams(id, over, away = true, online?.video.takeIf { video?.copy != null })
                    over -> streams(id, over)
                    else -> nearShorts.take(id)
                }
                settle(loaded)
                // Read only now: the finger may have moved on since the error.
                val position = linked?.takeIf { loaded.stream == null && it < loaded.seconds * 1_000 } ?: when {
                    loaded.stream?.live == true && player.duration == C.TIME_UNSET -> C.TIME_UNSET
                    // Negative once a stream no longer offers what was paused.
                    player.mediaItemCount > 0 -> player.currentPosition.coerceAtLeast(0)
                    else -> (if (short != null) Start(0) else start.await()).also {
                        other = it.other
                        left = it.place
                    }.place
                }
                linked = null
                upcoming = null
                if (scene.waiting != id) player.setMediaSource(if (position == left) FromKeyFrame(source, position) else source, position)
                scene.waiting = null
                player.prepare()
                loading = false
                notStarted = null
                show(id, loaded)
                if (player.isPlaying) begin()
                if (reel == null && !app.shorts.on) reel = short?.let { reelOf(it, loaded) }
                prepareNext()
            } catch (e: NotStarted) {
                e.start?.let { app.reminders.move(id, it) }
                val next = if (passes) {
                    passOver(id, e.start)
                    queue.postpone(now())
                } else null
                if (next != null) return@launch play(next, skipped, passes = true)
                passes = false
                loading = false
                notStarted = e
                settle(e.video)
                show(id, e.video)
            } catch (e: Unplayable) {
                if (e.passing) fail(Message(e.message!!)) else skip(Message(e.message!!))
            } catch (_: Refused) {
                fail(Message(app.getString(R.string.playback_failed)))
            } catch (_: IOException) {
                disconnected()
            }
        }
    }

    private fun disconnected() {
        val reason = Message(app.getString(R.string.no_connection))
        if (back(reason)) return
        offline = true
        loading = false
        error = reason
    }

    /** A downloaded video that cannot stream goes on from its files. */
    private fun back(reason: Message): Boolean {
        if (!away) return false
        loading = false
        online = null
        quality = null
        rested = null
        message.value = reason
        return true
    }

    /** Asks YouTube which qualities it has of a video that plays from its files. */
    suspend fun lookOnline() {
        val id = id ?: return
        if (video?.copy == null || online != null) return
        val found = app.downloads.video(id) ?: return
        val qualities = withContext(Dispatchers.IO) { playable(DashManifestParser().parse(Uri.EMPTY, found.dash.byteInputStream())) }
        if (id == this.id && video?.copy != null) online = Online(found, qualities)
    }

    private fun playable(manifest: DashManifest) = manifest.getPeriod(0).adaptationSets
        .filter { it.type == C.TRACK_TYPE_VIDEO }
        .flatMap { set -> set.representations.map { it.format } }
        .filter { format -> MediaCodecUtil.getDecoderInfos(format.sampleMimeType!!, false, false).any { it.isFormatSupported(app, format) } }
        .map { pictureOf(it).quality }

    private suspend fun startOf(id: String) = withContext(storage) {
        val settings = app.storage.settings()
        start(app.storage.history().left(listOf(id)).first().firstOrNull(), settings.on(Switch.GoOn), settings.on(Switch.OfferOther))
    }

    private suspend fun streams(id: String, over: Boolean = false, away: Boolean = false, known: Video? = null): Pair<Video, MediaSource> {
        val copies = app.downloads.copies
        val (loaded, manifest, copy) = withContext(Dispatchers.IO) {
            val copy = if (away) null else copies.whole(id)
            val loaded = copy?.let(youtube::video) ?: known ?: youtube.video(id)
            val base = if (copy == null) Uri.EMPTY else copies.file(id, Copy.PICTURE).toUri()
            Triple(loaded, if (loaded.overHls) null else DashManifestParser().parse(base, loaded.dash.byteInputStream()), copy)
        }
        app.titles.learn(id, loaded.title)
        val metadata = MediaMetadata.Builder()
            .setTitle(loaded.title)
            .setArtist(loaded.author)
            .setArtworkUri(if (copy == null) loaded.thumbnail?.let(Uri::parse) else copies.file(id, Copies.THUMBNAIL).toUri())
            .build()
        val item = MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).setUri(loaded.hls.takeIf { loaded.overHls }).build()
        return loaded to when {
            manifest == null -> HlsMediaSource.Factory(streams).setPlaylistParserFactory(Playlists(id, over, app.dubbed())).createMediaSource(item)
            copy == null -> source(id, loaded).createMediaSource(manifest, item)
            else -> DashMediaSource.Factory(FileDataSource.Factory()).createMediaSource(manifest, item)
        }
    }

    private fun show(id: String, loaded: Video) {
        video = loaded
        copied = loaded.copy ?: copied.takeIf { away }
        live = loaded.stream?.live == true
        prefer()
        val told = current?.run { copy(title = loaded.title, channel = loaded.author, seconds = loaded.seconds, thumbnail = loaded.thumbnail, short = short || loaded.short, channelId = loaded.channel) }
        tell(told)
        if (loaded.short) scope.launch(storage) { app.storage.shorts().learn(id) }
        scope.launch(Dispatchers.Main.immediate) { loadSubscription(loaded.channel) }
        if (listed == null) listed = Listed(app.storage.library(), scope, listOf(id)) {
            listOf(Kept(id, "", loaded.title, loaded.author, loaded.seconds, loaded.thumbnail, 0, published(), short = loaded.short, channelId = loaded.channel))
        }
    }

    private fun tell(told: Queued?) {
        if (short != null) short = told else change(queue.copy(current = told))
    }

    private fun published() = about?.age?.let(::millisOf)?.let { now() - it } ?: current?.published

    /** Goes on after a video that cannot play. The second in a row stays with its [reason]. */
    private fun skip(reason: Message) {
        if (back(reason)) return
        val next = if (skipped || short != null) null else queue.advance(now(), played = false)
        if (next == null || next.current?.video == id) return fail(reason)
        offline = false
        message.value = Message(app.getString(R.string.passed_over, reason.text))
        play(next, skipping = true)
    }

    /** One without a known start, or late for it, gets another chance after a while. */
    private fun passOver(id: String, start: Long?) {
        change(queue.copy(later = queue.later + id))
        scope.launch {
            delay(((start ?: 0) - now()).coerceAtLeast(MINUTE_MS))
            change(queue.copy(later = queue.later - id))
        }
    }

    private fun fail(reason: Message) {
        if (back(reason)) return
        Steps.add(Step.VideoFailed)
        offline = false
        loading = false
        error = reason
    }

    /** Puts the start of the next video into the player shortly before the end of this one. */
    private fun prepareNext() {
        val last = sleep == Sleep.EndOfVideo
        val repeats = short != null || queue.repeat == Repeat.One
        val next = if (last || repeats) null else queue.next
        player.repeatMode = if (!last && repeats) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (upcoming != null && upcoming?.key != next?.key) {
            upcoming = null
            if (player.mediaItemCount > 1) player.removeMediaItem(1)
        }
        preparing?.cancel()
        if (next == null || upcoming != null || !player.isPlaying || player.duration == C.TIME_UNSET || player.isCurrentMediaItemLive) return
        val left = (player.duration - player.currentPosition - PREPARE_MS) / player.playbackParameters.speed
        preparing = scope.launch {
            delay(left.toLong())
            try {
                val (loaded, source) = streams(next.video)
                // By its turn it would already be behind.
                if (loaded.stream?.live == true) return@launch
                // Another round of the video that still plays starts over.
                val start = if (next.video == id) Start(0) else startOf(next.video)
                val placed = StartingAt(source, start.place)
                upcoming = Upcoming(next.key, next.video, loaded, start.other, placed)
                player.addMediaSource(placed)
            } catch (_: IOException) {
                // Its turn asks again and reports the error.
            } catch (e: NotStarted) {
                passOver(next.video, e.start)
            } catch (_: Unplayable) {
            }
        }
    }

    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
        val arrived = upcoming ?: return
        if (player.currentMediaItemIndex != 1) return
        val now = queue.advance(now()) ?: return
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) alone = true
        Steps.add(Step.NextVideo)
        reset()
        change(now)
        id = arrived.id
        player.removeMediaItem(0)
        show(arrived.id, arrived.video)
        arrived.source.place = 0
        other = arrived.other
        if (player.isPlaying) begin()
        loadAbout()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (!timeline.isEmpty && !player.isCurrentMediaItemDynamic) live = false
    }

    override fun onPlaybackStateChanged(state: Int) {
        countdown = null
        if (state != Player.STATE_ENDED) return
        record()
        alone = true
        if (sleep == Sleep.EndOfVideo) fallAsleep() else if (queue.next == null) suggest() else goOn()
    }

    private suspend fun countDown(sleep: Sleep.At) {
        var warning: Message? = null
        try {
            while (sleep.left > 0) {
                val left = sleep.left
                sleep.minutes = minutes(left)
                player.volume = loudness(left)
                val fading = player.volume < 1
                if (warning == null && left <= MINUTE_MS && !fading && player.isPlaying) {
                    warning = Message(app.getString(R.string.stops_soon), longer = { this.sleep = Sleep.At(sleep.time + LONGER_MS) })
                    message.value = warning
                }
                delay(if (fading) FADE_STEP_MS else SLEEP_STEP_MS)
            }
            // The phone itself slept through the end, so what plays now was started after it.
            if (sleep.left < -MINUTE_MS) this.sleep = null else fallAsleep()
        } finally {
            scenes.forEach { it.player.volume = 1f }
            if (warning != null && message.value === warning) message.value = null
        }
    }

    private fun fallAsleep() {
        player.pause()
        countdown = null
        sleep = null
    }

    /** The video has ended, and the queue with it. */
    private fun suggest() {
        offer = null
        val now = SystemClock.uptimeMillis()
        val time = app.getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(FOLLOW_MS, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        countdown = now..now + time
        if (!visible || floating) return follow()
        counting?.cancel()
        counting = scope.launch {
            delay(time.toLong())
            follow()
        }
    }

    /** Does not wait any longer. */
    fun follow() {
        val video = following?.video
        countdown = null
        if (video != null) play(queue.adding { playOne(video.kept(null), now()) }) {
            views = video.views
            picture = video.picture
        }
    }

    override fun onPositionDiscontinuity(before: Player.PositionInfo, after: Player.PositionInfo, reason: Int) {
        if (from != null || before.mediaItemIndex != after.mediaItemIndex) record(before.positionMs)
        if (from != null) from = steady(after.positionMs)
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) left = 0
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            if (!player.isScrubbingModeEnabled) staying = unwanted.around(after.positionMs, end)
            prepareNext()
        }
        watch()
    }

    override fun onIsLoadingChanged(isLoading: Boolean) {
        app.downloads.yields.value = isLoading
    }

    override fun onPlaybackParametersChanged(parameters: PlaybackParameters) {
        prepareNext()
        watch()
    }

    /** The last place a seek lands at: the player stops it 1 ms before the video is over. */
    private val end get() = player.duration - 1

    /** Waits for the next end of a part or a caption. Whatever moves the video, or changes them, starts it anew. */
    private fun watch() {
        watching?.cancel()
        watching = scope.launch {
            while (!player.isScrubbingModeEnabled) {
                val position = player.currentPosition
                staying = staying?.takeIf { position in it }
                caption = lines.at(position)
                skippable = offered.find { position in it && position < end }
                if (!player.isPlaying) return@launch
                val part = passed.find { position in it && position < end }
                if (part != null) {
                    skip = Skip(part, position, SystemClock.uptimeMillis(), leap(part))
                    return@launch
                }
                val read = if (visible) lines else emptyList()
                val next = ((passed + offered + listOfNotNull(staying)).flatMap { listOf(it.from, it.until) } + read.flatMap { listOf(it.from, it.until) }).filter { it > position }.minOrNull() ?: return@launch
                delay(((next - position) / player.playbackParameters.speed).toLong().coerceAtLeast(1))
            }
        }
    }

    /** What the clock shows at [position], or as the length if it is the end. */
    fun running(position: Long) = if (app.settings[Switch.LengthWithoutParts]) passed.without(position) else position

    fun skipPart() {
        skippable?.let(::leap)
    }

    /** Null while the history is paused. */
    private fun leap(part: Segment): Skipped? {
        val until = minOf(part.until, end)
        val skipped = if (app.settings[Switch.PauseHistory]) null else Skipped(LocalDate.now().year, until - player.currentPosition)
        if (skipped != null) scope.launch(storage) { app.storage.skipped().add(skipped.year, skipped.time) }
        player.seekTo(until)
        return skipped
    }

    fun bringBack() {
        val skip = skip ?: return
        this.skip = null
        kept += skip.part
        skip.counted?.let { scope.launch(storage) { app.storage.skipped().takeBack(it.year, it.time) } }
        player.seekTo(skip.position)
    }

    fun touched() {
        alone = false
    }

    fun forget(skip: Skip) {
        if (this.skip === skip) this.skip = null
    }

    fun toHighlight() {
        jump?.let { player.seekTo(it.place) }
        jump = null
    }

    fun forget(offer: Offer) {
        if (jump === offer) jump = null
    }

    private fun now() = System.currentTimeMillis()

    /** The video plays, for the first time or again. */
    private fun begin() {
        val video = video ?: return
        val current = current ?: return
        from = steady(player.currentPosition)
        check(video)
        other?.let { offer = Offer(it, SystemClock.uptimeMillis()) }
        other = null
        if (opening?.key == current.key) return
        val new = Opening(UUID.randomUUID().toString(), current.video, video.title, video.channel, video.author, video.seconds, video.thumbnail, published(), now(), reached(player.currentPosition), short = video.short, alone = alone)
        opening = Recorded(current.key, new.id)
        write {
            history().add(new)
            learn(null, new, history(), preferences(), new.opened)
        }
    }

    /** Not earlier, or it would slow down the start. */
    private fun check(video: Video) {
        scope.launch(Dispatchers.IO) {
            try {
                video.check()
            } catch (_: IOException) {
                // The stream itself reports the error once it gets there.
            } catch (_: Unplayable) {
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    /** The places of a stream mean nothing later, and at live they stand still while it plays. */
    private fun reached(place: Long) = if (video?.stream == null) maxOf(place, left) else 0
    private fun steady(place: Long) = if (video?.stream == null) place else SystemClock.elapsedRealtime()

    private fun record(place: Long = player.currentPosition) {
        val opening = opening?.takeIf { it.key == current?.key } ?: return
        val length = video?.seconds ?: return
        val now = steady(place)
        val more = from?.let { (now - it).coerceAtLeast(0) } ?: 0
        val published = published()
        val reached = reached(place)
        val alone = alone
        if (from != null) from = now
        write {
            val before = history().opening(opening.id) ?: return@write
            history().reach(opening.id, reached, more, watched(reached, length), alone, published)
            learn(before, before.copy(played = before.played + more, alone = before.alone && alone), history(), preferences(), now())
        }
    }

    fun tap(thumb: Shelf) {
        val listed = listed ?: return
        val video = video ?: return
        val before = listed.lists?.shelves() ?: return
        listed.tap(thumb)
        val after = before.tapped(thumb)
        fun change(shelf: Shelf) = after.count { it == shelf } - before.count { it == shelf }
        write { preferences().learn(video.channel, video.author, change(Shelf.Liked) * LIKE, change(Shelf.Disliked) * DISLIKE, now()) }
    }

    private fun write(change: Storage.() -> Unit) {
        scope.launch(storage) {
            app.storage.runInTransaction { if (!app.storage.settings().on(Switch.PauseHistory)) app.storage.change() }
        }
    }

    fun takeOffer() {
        offer?.let { player.seekTo(it.place) }
        offer = null
    }

    fun decline() {
        offer = null
        countdown = null
    }

    /** Both ends of [time] are times of [SystemClock.uptimeMillis]. */
    data class Following(val video: SearchResult, val time: LongRange) {
        var left by mutableFloatStateOf(1f)
    }

    /** [since] is a time of [SystemClock.uptimeMillis]. */
    class Offer(val place: Long, val since: Long)

    /** [position] is where [part] would have gone on, [since] a time of [SystemClock.uptimeMillis]. */
    class Skip(val part: Segment, val position: Long, val since: Long, val counted: Skipped?)

    /** The [queue] before somebody opened a video, the one that has [added] it, and what its current video goes on with. */
    private data class Below(
        val queue: Queue,
        val added: Queue,
        val place: Long?,
        val speed: Float?,
        val quality: Int?,
        val heard: String?,
        val track: Track?,
        val picked: Boolean,
        val views: String?,
        val picture: String?,
        val opening: Recorded?,
    )

    /** Which row of the history belongs to which place in the queue. */
    private class Recorded(val key: Long, val id: String)

    private class Online(val video: Video, val qualities: List<Int>)

    private class Upcoming(val key: Long, val id: String, val video: Video, val other: Long?, val source: StartingAt)

    /** The player arrives at [place] by itself, so nothing of the beginning is seen or heard. Repeating the video uses it as well, so it is 0 from then on. */
    private class StartingAt(source: MediaSource, @Volatile var place: Long) : WrappingMediaSource(source) {
        override fun onChildSourceInfoRefreshed(newTimeline: Timeline) = refreshSourceInfo(
            object : ForwardingTimeline(newTimeline) {
                override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long) =
                    super.getWindow(windowIndex, window, defaultPositionProjectionUs).also { if (place > 0) it.defaultPositionUs = Util.msToUs(place) }
            },
        )
    }

    fun loadAbout() {
        val id = id ?: return
        about = null
        aboutError = null
        loadingAbout?.cancel()
        loadingAbout = scope.launch(Dispatchers.Main.immediate) {
            launch { counted = service(Switch.ShowDislikes) { compact(youtube.dislikes(id)) }.orEmpty() }
            launch {
                val copies = app.downloads.copies
                marked = service(Switch.SponsorBlock) { copies.parts(id) }.orEmpty()
                launch { service(Switch.SponsorBlock) { copies.askParts(id) }?.let { marked = it } }
                val mark = snapshotFlow { highlight.takeIf { playing && app.settings[highlighting] == Skipping.Button } }.filterNotNull().first()
                if (player.currentPosition < mark) jump = Offer(mark, SystemClock.uptimeMillis())
            }
            try {
                val (loaded, first) = withContext(Dispatchers.IO) {
                    val about = youtube.about(id)
                    about to app.watched.unopened(about.related)
                }
                about = loaded
                current?.takeIf { it.title.isEmpty() }?.let { tell(it.copy(title = loaded.title, channel = loaded.channel)) }
                related.show(first.items, first.next)
                snapshotFlow { related.items.isNotEmpty() || related.rest !is Feed.Rest.Loading }.first { it }
                if (player.playbackState == Player.STATE_ENDED && player.playWhenReady) suggest()
            } catch (_: IOException) {
                about = withContext(Dispatchers.IO) { app.downloads.copies.whole(id)?.about }
                aboutError = Message(app.getString(R.string.loading_failed))
            } catch (_: IllegalArgumentException) {
                aboutError = Message(app.getString(R.string.loading_failed))
            }
        }
    }

    /** The video plays without the services of others, so nobody is told that one failed. None learns of it before its [switch] is on. */
    private suspend fun <T> service(switch: Switch, ask: () -> T): T? {
        snapshotFlow { app.settings[switch] }.first { it }
        return try {
            withContext(Dispatchers.IO) { ask() }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun source(id: String, video: Video) = DashMediaSource.Factory(
        StreamChunks({ FastestServer(streams, video) }) { server ->
            CacheDataSource.Factory()
                .setCache(cache)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                // Every answer names new URLs for the same stream.
                .setCacheKeyFactory { spec -> id + streamOf(spec.uri.toString()) }
                .setUpstreamDataSourceFactory { server }
                .createDataSource()
        },
        null,
    ).setLoadErrorHandlingPolicy(StreamErrors)

    private fun loadVideoWhileVisible() {
        if (!visible && !player.isPlaying) return
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !visible).build()
    }

    override fun onTracksChanged(tracks: Tracks) {
        this.tracks = tracks
        rested?.let(::offerPlayer)
    }

    /** At first the player only takes the streams of 1 codec that fit the display. This loads the video anew, so only a quality that is missing there does it. */
    private fun offerPlayer(quality: Int) {
        if (!visible) return
        val streams = player.currentTracks.streams().filter { it.quality == quality }
        if (streams.any { it.group.isTrackSelected(it.index) }) return
        val group = streams.map { it.group }.maxWithOrNull(compareBy({ it.getTrackFormat(0).sampleMimeType in hardware }, { it.isSelected })) ?: return
        val override = TrackSelectionOverride(group.mediaTrackGroup, (0 until group.length).filter(group::isTrackSupported))
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(override).build()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        playing = isPlaying
        loadVideoWhileVisible()
        prepareNext()
        watch()
        if (isPlaying) {
            skipped = false
            if (short == null) change(queue.copy(current = queue.current?.copy(played = true)))
            begin()
        } else {
            record()
            from = null
        }
        recording?.cancel()
        if (isPlaying) recording = scope.launch {
            while (true) {
                delay(RECORD_MS)
                record()
                if (live) mended = false
            }
        }
        // Not earlier: creating the session delays the first picture.
        if (isPlaying) bind()
    }

    /** The app is about to lose the screen. In battery saver only a foreground service keeps its network. */
    fun leave() {
        record()
        if (loading) bind()
    }

    private fun bind() = app.bindService(Intent(app, PlaybackService::class.java), service, Context.BIND_AUTO_CREATE)

    override fun onPlayerErrorChanged(error: PlaybackException?) {
        if (error == null) {
            this.error = null
            return
        }
        val causes = generateSequence<Throwable>(error) { it.cause }
        val unplayable = causes.firstNotNullOfOrNull { it as? Unplayable }
        when {
            // Its download was deleted meanwhile.
            error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> load()
            unplayable?.passing == true -> fail(Message(unplayable.message!!))
            isOffline(error.errorCode) -> disconnected()
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                player.seekTo(0)
                player.prepare()
            }
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED && scenes.any { it !== scene && it.player.playbackState != Player.STATE_IDLE } -> {
                scenes.forEach { if (it !== scene) it.player.stop() }
                player.prepare()
            }
            !live && youtube.refusing && video?.hls != null && causes.any { it is Refused } -> load()
            (mended || !live) && causes.any { it is HlsPlaylistTracker.PlaylistStuckException } -> load(over = true)
            // The addresses of a stream hold for 6 h.
            (live || isDamaged(error)) && !mended -> {
                mended = true
                // The player also reads ahead in the next video and does not tell which of them failed.
                load(damaged = listOfNotNull(id, upcoming?.id))
            }
            else -> skip(Message(app.getString(R.string.playback_failed)))
        }
    }

    private object StreamErrors : DefaultLoadErrorHandlingPolicy() {
        override fun isEligibleForFallback(exception: IOException) =
            exception is HttpDataSourceException

        override fun getRetryDelayMsFor(info: LoadErrorInfo) =
            if (info.exception is Refused) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    /** Names the pictures by their [video], so that a chosen quality finds them, and the sounds like our own manifest does. YouTube marks the end of a stream that is [over] too late. */
    private class Playlists(private val video: String, private val over: Boolean, private val dubbed: Locale?) : HlsPlaylistParserFactory {
        override fun createPlaylistParser() = ParsingLoadable.Parser<HlsPlaylist> { uri, input ->
            val playlist = HlsPlaylistParser().parse(uri, playable(input.readBytes().decodeToString()).byteInputStream())
            if (playlist is HlsMultivariantPlaylist) named(playlist) else playlist
        }

        override fun createPlaylistParser(playlist: HlsMultivariantPlaylist, previous: HlsMediaPlaylist?): ParsingLoadable.Parser<HlsPlaylist> {
            val parser = HlsPlaylistParser(playlist, previous)
            return if (over) ParsingLoadable.Parser { uri, input -> parser.parse(uri, SequenceInputStream(input, "\n#EXT-X-ENDLIST\n".byteInputStream())) } else parser
        }

        private fun named(playlist: HlsMultivariantPlaylist) = playlist.run {
            val usual = audios.map { Sound(it.name, it.name) }.usual(dubbed)?.id
            HlsMultivariantPlaylist(
                baseUri, tags, variants.map { it.copyWithFormat(it.format.buildUpon().setLabel(video).build()) },
                videos,
                audios.map {
                    val format = it.format.buildUpon().setLabel(labelOf(video, it.name)).setRoleFlags(if (it.name == usual) 0 else C.ROLE_FLAG_DUB).build()
                    HlsMultivariantPlaylist.Rendition(it.url, format, it.groupId, it.name, it.stableRenditionId)
                },
                subtitles, closedCaptions, muxedAudioFormat, muxedCaptionFormats,
                hasIndependentSegments, variableDefinitions, sessionKeyDrmInitData, contentSteeringInfo,
            )
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3_000
        const val ADDRESS_TIMEOUT_MS = 3_000L

        /** So long the decoder of the next Short would hold up the start of the open one, both are on 1 thread. */
        const val START_MS = 400

        /** With so much loaded, the next Short may share the line, and with so little it gives it back. */
        const val ENOUGH_MS = 10_000
        const val LITTLE_MS = 2_000
        const val REST_MS = 300L
        const val CATCH_UP_MS = 500L
        const val PREPARE_MS = 20_000
        const val FOLLOW_MS = 5_000
        const val RECORD_MS = 10_000L
        const val LONGER_MS = 15 * MINUTE_MS
        const val SLEEP_STEP_MS = 1_000L
        const val FADE_STEP_MS = 50L
    }
}
