package io.github.redshark_dev.remora

import android.app.Application

class Remora : Application() {
    val playback by lazy { Playback(this) }
}
