package io.github.redshark_dev.remora

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class Learned(private val anything: Flow<Boolean> = flowOf(true)) : Preferences {
    private val stored = mutableMapOf<String, Preference>()
    override fun learned() = anything
    override fun forget() = stored.clear()
    override fun all() = stored.values.toList()
    override fun of(channel: String) = stored[channel]
    override fun put(preference: Preference) {
        stored[preference.channel] = preference
    }
}
