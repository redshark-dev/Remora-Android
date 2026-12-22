package io.github.redshark_dev.remora

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import io.github.redshark_dev.remora.youtube.videoId

class MainActivity : ComponentActivity() {
    private val playback get() = (application as Remora).playback
    private var inPictureInPicture by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (playback.id == null || savedInstanceState == null && !fromRecents) open(intent)
        setContent {
            if (playback.id != null) {
                PlayerScreen(playback, inPictureInPicture)
            } else {
                Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    BasicText(stringResource(R.string.empty), style = TextStyle(Color.White, 18.sp, textAlign = TextAlign.Center))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onStart() {
        super.onStart()
        playback.visible = true
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playback.visible = false
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        val dismissed = !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (dismissed) playback.player.pause()
    }

    private fun open(intent: Intent) {
        val link = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        videoId(link)?.let(playback::open)
    }
}
