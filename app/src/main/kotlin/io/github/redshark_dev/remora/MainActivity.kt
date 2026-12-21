package io.github.redshark_dev.remora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        setContent {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                BasicText(stringResource(R.string.app_name), style = TextStyle(Color.White, 32.sp))
            }
        }
    }
}
