package io.github.redshark_dev.remora

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class Learned(private val anything: Flow<Boolean> = flowOf(true), private val tired: List<String> = emptyList()) : Preferences {
    private val stored = mutableMapOf<String, Preference>()
    private var words = emptyList<Word>()
    override fun learned() = anything
    override fun words() = words
    override fun subscribed() = emptyList<String>()
    override fun like(words: List<Word>) {
        this.words += words
    }
    override fun forgetChannels() = stored.clear()
    override fun forgetWords() {
        words = emptyList()
    }
    override fun taught() = emptyList<Preference>()
    override fun share(video: String, channel: String, name: String, now: Long) = error("")
    override fun show(video: String, channel: String?, name: String, now: Long) = error("")
    override fun linger(video: String, now: Long) = error("")
    override fun tired() = tired
    override fun forgetShown(before: Long) = Unit
    override fun forgetShared() = Unit
    override fun forgetKept() = Unit
    override fun forgetSubscribed() = Unit
    override fun all() = stored.values.toList()
    override fun of(channel: String) = stored[channel]
    override fun put(preference: Preference) {
        stored[preference.channel] = preference
    }
}
