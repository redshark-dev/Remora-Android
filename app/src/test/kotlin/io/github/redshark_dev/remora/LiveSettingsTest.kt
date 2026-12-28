package io.github.redshark_dev.remora

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlin.test.Test
import kotlin.test.assertEquals

class LiveSettingsTest {
    @Test
    fun `an unknown value counts as the default`() {
        for ((stored, option) in listOf(null to Theme.System, "Dark" to Theme.Dark, "Sepia" to Theme.System)) assertEquals(option, theme.of(stored))
        assertEquals(Jump.Ten, doubleTap.of(null))
        assertEquals(Forget.Week, forgetWaiting.of(null))
    }

    @Test
    fun `a country YouTube does not know gives way`() {
        val cases = listOf((null to "AT") to "AT", ("" to "AT") to "AT", ("DE" to "AT") to "DE", ("XX" to "AT") to "AT", (null to "AQ") to "US", (null to "") to "US")
        for ((chosen, country) in cases) assertEquals(country, country(chosen.first, chosen.second), "$chosen")
    }

    @Test
    fun `gestures vibrate without the buttons`() {
        val gesture = HapticFeedbackType.GestureThresholdActivate
        val button = HapticFeedbackType.Confirm
        val cases = listOf(Vibration.All to (true to true), Vibration.Gestures to (true to false), Vibration.Off to (false to false))
        for ((vibration, allowed) in cases) assertEquals(allowed, vibration.allows(gesture) to vibration.allows(button), vibration.name)
    }

    @Test
    fun `a licence flows without its line breaks`() {
        assertEquals(listOf("Title", "1. First line and second.", "End"), paragraphs("\n    Title\n\n  1. First line\n     and second.\n   \n\nEnd\n"))
    }
}
