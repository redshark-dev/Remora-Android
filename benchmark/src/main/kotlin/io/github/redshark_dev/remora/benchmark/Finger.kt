package io.github.redshark_dev.remora.benchmark

import android.os.ParcelFileDescriptor.AutoCloseOutputStream
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry

private const val FULL = 4095

/** A touchscreen of its own. The kernel raises the clocks for it as for a real one; the swipes of UiAutomator never pass there. */
class Finger : AutoCloseable {
    private val commands = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("uinput -").let { (_, input) -> AutoCloseOutputStream(input) }

    init {
        val axes = listOf(0x2f to 9, 0x35 to FULL, 0x36 to FULL, 0x39 to 65535)
        send(
            """{"id":1,"command":"register","name":"finger","vid":1,"pid":1,"bus":"usb",
            "configuration":[{"type":100,"data":[1,3]},{"type":101,"data":[330]},{"type":103,"data":${axes.map { it.first }}},{"type":110,"data":[1]}],
            "abs_info":${axes.map { (code, most) -> """{"code":$code,"info":{"value":0,"minimum":0,"maximum":$most,"fuzz":0,"flat":0,"resolution":0}}""" }}}""",
        )
    }

    fun flings(top: Double = 0.25, bottom: Double = 0.75) {
        repeat(4) { swipe(bottom, top) }
        repeat(4) { swipe(top, bottom) }
    }

    /** Returns when the finger leaves the screen. */
    fun tap(x: Double, y: Double, onLift: () -> Unit) {
        send(touch(3, 0x39, 1, 1, 330, 1, 3, 0x35, (FULL * x).toInt(), 3, 0x36, (FULL * y).toInt()))
        SystemClock.sleep(80)
        onLift()
        send(touch(3, 0x39, -1, 1, 330, 0))
    }

    /** Rests for 48 ms before it moves, then takes 8 ms for each of the [steps]. Returns [rest] ms after the finger has left the screen. */
    fun swipe(from: Double, to: Double, steps: Int = 15, rest: Long = 1_700, onLift: (() -> Unit)? = null) {
        send(touch(3, 0x39, 1, 1, 330, 1, 3, 0x35, FULL * 3 / 4, 3, 0x36, (FULL * from).toInt()) + delay(48))
        send((1..steps).joinToString("") { delay(8) + touch(3, 0x36, (FULL * (from + (to - from) * it / steps)).toInt()) })
        if (onLift != null) {
            SystemClock.sleep(48 + 8L * steps)
            onLift()
        }
        send(touch(3, 0x39, -1, 1, 330, 0))
        SystemClock.sleep(rest)
    }

    private fun touch(vararg events: Int) = """{"id":1,"command":"inject","events":${events.toList() + listOf(0, 0, 0)}}"""

    private fun delay(ms: Int) = """{"id":1,"command":"delay","duration":$ms}"""

    private fun send(text: String) {
        commands.write(text.toByteArray())
        commands.flush()
    }

    override fun close() = commands.close()
}
