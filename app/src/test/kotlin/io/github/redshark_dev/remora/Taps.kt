package io.github.redshark_dev.remora

import java.util.concurrent.ConcurrentHashMap

class Taps : PostTaps {
    private val stored = ConcurrentHashMap<String, PostTap>()

    override fun all() = stored.values.toList()

    override fun put(tap: PostTap) {
        stored[tap.post] = tap
    }
}
