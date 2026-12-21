package io.github.redshark_dev.remora

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.redshark_dev.remora.youtube.videoId

class MainActivity : ComponentActivity() {
    private val playback by viewModels<Playback>()

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        if (playback.id == null) open(intent)
        setContent {
            if (playback.id != null) {
                PlayerScreen(playback)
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

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playback.player.pause()
    }

    private fun open(intent: Intent) {
        val link = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        videoId(link)?.let(playback::open)
    }
}
