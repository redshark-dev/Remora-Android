@file:OptIn(ExperimentalMacrobenchmarkApi::class)

package io.github.redshark_dev.remora.benchmark

import android.os.SystemClock
import android.widget.EditText
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val LENGTH = Pattern.compile("[\\d:]+")

@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun flingResults() = rule.measureRepeated(
        packageName = APP,
        metrics = listOf(FrameTimingMetric()),
        // Every other mode uninstalls the app on Android 13, and its data with it.
        compilationMode = CompilationMode.Ignore(),
        iterations = 10,
        setupBlock = {
            killProcess()
            startActivityAndWait()
            val field = checkNotNull(device.wait(Until.findObject(By.clazz(EditText::class.java)), 5_000))
            field.click()
            field.text = "big buck bunny"
            device.pressEnter()
            check(device.wait(Until.hasObject(By.pkg(APP).text(LENGTH)), 15_000)) { "No results" }
            device.waitForIdle()
        },
    ) {
        val x = device.displayWidth / 2
        val top = device.displayHeight / 4
        val bottom = device.displayHeight * 3 / 4
        repeat(4) { fling(x, bottom, top) }
        repeat(4) { fling(x, top, bottom) }
    }

    // Compose never reports that a list came to rest, so UiObject2.fling would wait for its timeout.
    private fun MacrobenchmarkScope.fling(x: Int, from: Int, to: Int) {
        device.swipe(x, from, x, to, 8)
        SystemClock.sleep(1_500)
    }
}
