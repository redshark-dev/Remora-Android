package io.github.redshark_dev.remora

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.redshark_dev.remora.youtube.Link
import io.github.redshark_dev.remora.youtube.linkIn
import kotlinx.coroutines.flow.filterNotNull

class MainActivity : ComponentActivity() {
    private val app get() = application as Remora
    private val playback get() = app.playback
    private val search by viewModels<Search> { viewModelFactory { initializer { Search(app.youtube, app.shorts::hides) } } }
    private val news by viewModels<News> { viewModelFactory { initializer { app.news() } } }
    private val links by viewModels<Links> { viewModelFactory { initializer { Links(app) } } }
    private val history by viewModels<OpenHistory> { viewModelFactory { initializer { OpenHistory(app.storage.history(), app.shorts) } } }
    private var inPictureInPicture by mutableStateOf(false)
    private var orientation = Configuration.ORIENTATION_UNDEFINED

    override fun onCreate(savedInstanceState: Bundle?) {
        // First, because the player may be what crashes.
        if (app.crashes.atStart()) {
            super.onCreate(savedInstanceState)
            startActivity(Intent(this, CrashActivity::class.java))
            return finish()
        }
        // Every later rotation applies the style of the first call again, so that one has to know the player.
        val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { playback.large || it.configuration.isNightModeActive }
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        orientation = resources.configuration.orientation
        measure()
        open(intent, savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)
        var composed = false
        window.decorView.viewTreeObserver.addOnPreDrawListener { composed }
        setContent {
            if (app.shorts.hidden == null || !app.home.known) return@setContent
            SideEffect { composed = true }
            // Android 13 enters picture-in-picture by itself on Home, but not on back. First, so every other handler goes before it.
            BackHandler(playback.playing) {
                if (!app.settings[Switch.SmallWindow] || !enterPictureInPictureMode(PictureInPictureParams.Builder().build())) moveTaskToBack(true)
            }
            val shared = remember { mutableStateOf<Shared?>(null) }
            val playing = playback.id != null
            val large = playback.large
            val short = playback.short != null
            LaunchedEffect(large) {
                enableEdgeToEdge(bars, bars)
                app.lists.forgetAsked()
                app.downloads.asked = null
            }
            LaunchedEffect(playback.id.takeIf { large }) { shared.value = null }
            LaunchedEffect(Unit) {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    withFrameNanos {}
                    app.crashes.look()
                    app.backup.plan()
                    app.updates.look()
                    app.downloads.look()
                    app.exports.look()
                }
            }
            val asks = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(Unit) {
                var before = Int.MAX_VALUE
                app.downloads.wanted.filterNotNull().collect {
                    if (it.size > before && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) asks.launch(Manifest.permission.POST_NOTIFICATIONS)
                    before = it.size
                }
            }
            val free = !playing && !app.home.asking
            val crashed = app.crashes.notice && free
            val update = app.updates.notice.takeIf { free && !crashed }
            // Ends with its player, or one still on its way would move the next.
            val scope = key(playing, short) { rememberCoroutineScope() }
            val sunk = remember { mutableFloatStateOf(1f) }
            // Stays down after a video, so the card does not come up again behind it.
            val mini = remember(playing, short) {
                if (playing) sunk.floatValue = 0f
                Mini(playback, scope, sunk)
            }
            val phone = LocalHapticFeedback.current
            val haptics = remember(phone) { Haptics(phone, app.settings) }
            val searchFor = remember { { text: String ->
                links.makeRoom()
                search.asked = text
            } }
            CompositionLocalProvider(LocalIndication provides Press, LocalHapticFeedback provides haptics, LocalSettings provides app.settings, LocalMessage provides playback.message, LocalMyLists provides app.lists, LocalShared provides shared, LocalTitles provides app.titles, LocalHome provides app.home, LocalPlayback provides playback, LocalWatched provides app.watched, LocalSearches provides app.searches, LocalUpdates provides app.updates, LocalCrashes provides app.crashes, LocalBackup provides app.backup, LocalDownloads provides app.downloads, LocalExports provides app.exports, LocalBells provides app.bells, LocalReminders provides app.reminders, LocalSearchFor provides searchFor, LocalSunk provides sunk::floatValue) {
                Box(Modifier.showWhile { !playing || !short && !mini.large && !inPictureInPicture }) {
                    CompositionLocalProvider(LocalJoined provides (playing || crashed || update != null), LocalSeen provides { playback.id == null || !short && !mini.large }) {
                        LinkPages(links, playback::open) { SearchScreen(search, { news }, { history }, playback::open) }
                    }
                }
                if (crashed) Box(Modifier.fillMaxSize()) { CrashNotice(app.crashes, sunk) }
                if (update != null) Box(Modifier.fillMaxSize()) { UpdateNotice(update, app.updates, sunk) }
                if (short) ShortScreen(playback, inPictureInPicture)
                else if (playing) CompositionLocalProvider(LocalSeen provides { !mini.small }) { PlayerScreen(playback, mini, inPictureInPicture) }
                if (!large) app.lists.asked?.let {
                    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
                    Box(Modifier.fillMaxSize()) { SaveTo(app.lists, it, systemColours(), bottom, true, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.66f)) }
                }
                if (!large) shared.value?.let {
                    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
                    Box(Modifier.fillMaxSize()) { ShareSheet(it, systemColours(), bottom, true, Modifier.align(Alignment.BottomCenter).statusBarsPadding()) { shared.value = null } }
                }
                if (!large) app.updates.shown?.let { Box(Modifier.fillMaxSize()) { NewsSheet(it, app.updates) } }
                if (!large && app.crashes.shown) app.crashes.last?.let {
                    LaunchedEffect(it) { app.crashes.dismiss() }
                    Box(Modifier.fillMaxSize()) { CrashSheet(it) { app.crashes.hide() } }
                }
                if (!inPictureInPicture) app.downloads.asked?.let { Box(Modifier.fillMaxSize()) { DownloadSheet(it, app.downloads, playback, large) } }
                if (!inPictureInPicture) Messages(if (large) dark else systemColours())
                if (!inPictureInPicture && mini.lock.on) Locked(mini.lock)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent, true)
    }

    override fun onStart() {
        super.onStart()
        Steps.add(Step.AppShown)
        if (!playback.visible) app.home.open()
        playback.visible = true
        playback.touched()
    }

    override fun onUserInteraction() = playback.touched()

    override fun onPause() {
        super.onPause()
        playback.leave()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        Steps.add(Step.AppLeft)
        playback.visible = false
    }

    private fun measure() {
        playback.window = windowManager.currentWindowMetrics.bounds.let { IntSize(it.width(), it.height()) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        measure()
        if (newConfig.orientation == orientation) return
        orientation = newConfig.orientation
        Steps.add(if (orientation == Configuration.ORIENTATION_LANDSCAPE) Step.TurnedSideways else Step.TurnedUpright)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        if (isInPictureInPictureMode) Steps.add(Step.SmallWindow)
        playback.floating = isInPictureInPictureMode
        val dismissed = !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (dismissed) playback.player.pause()
    }

    /** An intent that is not [new] comes back with the app, which then goes on with the video. */
    private fun open(intent: Intent, new: Boolean) {
        val text = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        if (new) links.open(text) else if (playback.id == null) (linkIn(text) as? Link.Video)?.let { playback.open(linked(it.id)) }
    }
}
