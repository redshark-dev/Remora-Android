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
    fun `swiping keeps its 4 places or the default`() {
        val default = listOf(Swiping.Next, Swiping.Last, Swiping.Saved, Swiping.List)
        val chosen = listOf(Swiping.Share, Swiping.Nothing, Swiping.Nothing, Swiping.Channel)
        for (stored in listOf(null, "", "Next,Last,Saved", "Next,Last,Saved,Gone")) assertEquals(default, placesOf(stored), stored)
        assertEquals(chosen, placesOf("Share,Nothing,Nothing,Channel"))
    }

    @Test
    fun `channels that play in full come back as they were written`() {
        for (channels in listOf(emptyMap(), mapOf("UC1" to "Name with spaces", "UC2" to "", "UC3" to "Ärzte"))) assertEquals(channels, inFullOf(asLines(channels)))
        assertEquals(emptyMap(), inFullOf(null))
    }

    @Test
    fun `an action that has a place swaps`() {
        val cases = listOf(
            Triple("Next,Last,Saved,List", 0 to Swiping.Watched, "Watched,Last,Saved,List"),
            Triple("Next,Last,Saved,List", 0 to Swiping.List, "List,Last,Saved,Next"),
            Triple("Next,Last,Saved,List", 1 to Swiping.Last, "Next,Last,Saved,List"),
            Triple("Nothing,Last,Saved,List", 1 to Swiping.Nothing, "Nothing,Nothing,Saved,List"),
            Triple("Nothing,Last,Saved,List", 0 to Swiping.Saved, "Saved,Last,Nothing,List"),
        )
        for ((before, choice, after) in cases) assertEquals(placesOf(after), placesOf(before).choosing(choice.first, choice.second), "$before $choice")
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
