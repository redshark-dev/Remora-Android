package io.github.redshark_dev.remora

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.redshark_dev.remora.youtube.videoId

class MainActivity : ComponentActivity() {
    private val playback by viewModels<Playback>()
    private val search by viewModels<Search> { viewModelFactory { initializer { Search((application as Remora).youtube) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (playback.id == null) open(intent)
        setContent {
            val playing = playback.id != null
            val saved = rememberSaveableStateHolder()
            LaunchedEffect(playing) {
                val bars = if (playing) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            BackHandler(playing, playback::close)
            if (playing) PlayerScreen(playback) else saved.SaveableStateProvider("search") { SearchScreen(search, playback::open) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playback.player.pause()
    }

    private fun open(intent: Intent) {
        val link = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        videoId(link)?.let(playback::open)
    }
}
