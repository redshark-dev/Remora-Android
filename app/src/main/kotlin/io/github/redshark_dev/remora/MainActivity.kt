package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.redshark_dev.remora.youtube.videoId

class MainActivity : ComponentActivity() {
    private val app get() = application as Remora
    private val playback get() = app.playback
    private val search by viewModels<Search> { viewModelFactory { initializer { Search(app.youtube, app.shorts::hides) } } }
    private val news by viewModels<News> { viewModelFactory { initializer { News(app.youtube, app.storage.subscriptions(), app.storage.posts(), app.shorts, app.watched::hidden) } } }
    private val history by viewModels<OpenHistory> { viewModelFactory { initializer { OpenHistory(app.storage.history(), app.shorts) } } }
    private var inPictureInPicture by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Every later rotation applies the style of the first call again, so that one has to know the player.
        val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { playback.id != null && !playback.mini || it.configuration.isNightModeActive }
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (playback.id == null || savedInstanceState == null && !fromRecents) open(intent)
        var composed = false
        window.decorView.viewTreeObserver.addOnPreDrawListener { composed }
        setContent {
            if (app.shorts.hidden == null || !app.home.known) return@setContent
            SideEffect { composed = true }
            // Android 13 enters picture-in-picture by itself on Home, but not on back. First, so every other handler goes before it.
            BackHandler(playback.playing) {
                if (!app.settings[Switch.SmallWindow] || !enterPictureInPictureMode(PictureInPictureParams.Builder().build())) moveTaskToBack(true)
            }
            val playing = playback.id != null
            val large = playing && !playback.mini
            LaunchedEffect(large) {
                enableEdgeToEdge(bars, bars)
                app.lists.forgetAsked()
            }
            LaunchedEffect(Unit) {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    withFrameNanos {}
                    app.backup.plan()
                    app.updates.look()
                }
            }
            val notice = app.updates.notice.takeIf { !playing && !app.home.asking }
            val scope = rememberCoroutineScope()
            val sunk = remember { mutableFloatStateOf(1f) }
            // Stays down after a video, so the card does not come up again behind it.
            val mini = remember(playing) {
                if (playing) sunk.floatValue = 0f
                Mini(playback, scope, sunk)
            }
            val phone = LocalHapticFeedback.current
            val haptics = remember(phone) { Haptics(phone, app.settings) }
            CompositionLocalProvider(LocalIndication provides Press, LocalHapticFeedback provides haptics, LocalSettings provides app.settings, LocalMessage provides playback.message, LocalMyLists provides app.lists, LocalTitles provides app.titles, LocalHome provides app.home, LocalPlayback provides playback, LocalWatched provides app.watched, LocalSearches provides app.searches, LocalUpdates provides app.updates, LocalBackup provides app.backup, LocalSunk provides sunk::floatValue) {
                Box(Modifier.showWhile { !playing || !mini.large && !inPictureInPicture }) {
                    CompositionLocalProvider(LocalJoined provides (playing || notice != null), LocalSeen provides { playback.id == null || !mini.large }) {
                        SearchScreen(search, { news }, { history }, playback::open)
                    }
                }
                if (notice != null) Box(Modifier.fillMaxSize()) { Notice(notice, app.updates, sunk) }
                if (playing) CompositionLocalProvider(LocalSeen provides { !mini.small }) { PlayerScreen(playback, mini, inPictureInPicture) }
                if (!large) app.lists.asked?.let {
                    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
                    Box(Modifier.fillMaxSize()) { SaveTo(app.lists, it, systemColours(), bottom, true, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.66f)) }
                }
                if (!large) app.updates.shown?.let { Box(Modifier.fillMaxSize()) { NewsSheet(it, app.updates) } }
                if (!inPictureInPicture) Messages(if (large) dark else systemColours())
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onStart() {
        super.onStart()
        if (!playback.visible) app.home.open()
        playback.visible = true
    }

    override fun onPause() {
        super.onPause()
        playback.leave()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playback.visible = false
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        playback.floating = isInPictureInPictureMode
        val dismissed = !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (dismissed) playback.player.pause()
    }

    private fun open(intent: Intent) {
        val link = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        videoId(link)?.let { playback.open(linked(it)) }
    }
}
