@file:OptIn(ExperimentalMacrobenchmarkApi::class, ExperimentalMetricApi::class)

package io.github.redshark_dev.remora.benchmark

import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.os.Trace
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.traceprocessor.TraceProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val FLOW = "io.github.aedev.flow"
private const val VIDEO = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
private const val SHORT = "https://www.youtube.com/shorts/CBpxsRd5u3Y"
private const val TAP = "tap video"

@RunWith(AndroidJUnit4::class)
class Comparison {
    @get:Rule
    val rule = MacrobenchmarkRule()

    private val finger = Finger()

    @After
    fun lift() = finger.close()

    @Test
    fun remoraColdStart() = coldStart(APP)

    @Test
    fun flowColdStart() = coldStart(FLOW)

    @Test
    fun remoraVideoFromLink() = videoFromLink(APP)

    @Test
    fun flowVideoFromLink() = videoFromLink(FLOW)

    @Test
    fun remoraVideoFromList() = videoFromList(APP)

    @Test
    fun flowVideoFromList() = videoFromList(FLOW)

    @Test
    fun remoraScroll() = scroll(APP)

    @Test
    fun flowScroll() = scroll(FLOW)

    @Test
    fun remoraScrollUnderMini() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            search()
            result().click()
            SystemClock.sleep(5_000)
            device.pressBack()
            find(By.desc("Pause"))
        },
    ) {
        finger.flings()
    }

    /** Needs a phone with enough subscriptions to fling through. */
    @Test
    fun remoraNewVideos() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            startActivityAndWait()
            find(By.desc("Library")).click()
            find(By.textEndsWith(" views"))
        },
    ) {
        finger.flings()
    }

    /** Needs the same phone. */
    @Test
    fun remoraChannels() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            startActivityAndWait()
            find(By.desc("Library")).click()
            find(By.textEndsWith(" channels")).click()
            find(By.descStartsWith("Unsubscribe from "))
            device.waitForIdle()
        },
    ) {
        finger.flings()
    }

    /** Needs the same phone. */
    @Test
    fun remoraChannelPage() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            startActivityAndWait()
            find(By.desc("Library")).click()
            find(By.textEndsWith(" channels")).click()
            find(By.text("CrashCourse")).click()
            find(By.text("Latest"))
            device.waitForIdle()
        },
    ) {
        finger.flings()
    }

    /** Needs a phone with a long history. */
    @Test
    fun remoraHistory() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            startActivityAndWait()
            find(By.desc("Library")).click()
            find(By.desc("History")).click()
            find(By.text("Pause"))
            device.waitForIdle()
        },
    ) {
        finger.flings()
    }

    /** Needs a phone with a filled start page. */
    @Test
    fun remoraHome() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            startActivityAndWait()
            find(By.textContains(" views"))
            device.waitForIdle()
        },
    ) {
        finger.flings()
    }

    @Test
    fun remoraRelated() = measure(
        APP,
        FrameTimingMetric(),
        setup = { video() },
    ) {
        // Below the video, which would follow the finger.
        finger.flings(top = 0.45, bottom = 0.85)
    }

    @Test
    fun remoraOpenComments() = measure(APP, FrameTimingMetric(), setup = { video() }) { openComments() }

    @Test
    fun remoraComments() = measure(APP, FrameTimingMetric(), setup = { video(); openComments() }) {
        finger.flings(top = 0.45, bottom = 0.85)
    }

    @Test
    fun remoraDescriptionInLandscape() = measure(
        APP,
        FrameTimingMetric(),
        setup = {
            video()
            // The first tap would only answer it.
            device.wait(Until.gone(By.text("From start")), 15_000)
            device.click(device.displayWidth / 2, device.displayHeight / 8)
            find(By.desc("Fullscreen")).click()
            // Until the controls are gone.
            SystemClock.sleep(6_000)
        },
    ) {
        device.click(device.displayWidth / 2, device.displayHeight / 4)
        // Sooner it would be the second tap of 2.
        SystemClock.sleep(500)
        find(By.textStartsWith("Big Buck Bunny")).click()
        find(By.desc("Share"))
        SystemClock.sleep(1_000)
        device.pressBack()
        SystemClock.sleep(1_000)
    }

    @Test
    fun remoraShorts() = measure(APP, FrameTimingMetric(), setup = { short() }) { finger.flings() }

    /** From letting go to the first frame of the next Short. The way is long enough to turn without any speed. */
    @Test
    fun remoraNextShort() = measure(APP, NextVideoFrame, setup = { clearCache(); short() }) {
        finger.swipe(0.85, 0.2) {
            Trace.beginSection(TAP)
            Trace.endSection()
        }
        waitForPlayback()
        SystemClock.sleep(2_000)
    }

    @Test
    fun remoraMiniPlayer() = miniPlayer(APP)

    @Test
    fun flowMiniPlayer() = miniPlayer(FLOW)

    /** As after an install, when no shader is stored yet. */
    @Test
    fun remoraFirstMiniPlayer() = miniPlayer(APP) { clearCache() }

    private fun miniPlayer(app: String, before: MacrobenchmarkScope.() -> Unit = {}) = measure(
        app,
        FrameTimingMetric(),
        setup = {
            before()
            search()
            result().click()
            SystemClock.sleep(5_000)
        },
    ) {
        finger.swipe(0.15, 0.85, steps = 62)
    }

    private fun videoFromList(app: String) = measure(
        app,
        FirstVideoFrame,
        setup = {
            clearCache()
            search()
            // The result can be hidden under Remora's search bar, which then takes the tap.
            if (result().visibleCenter.y > device.displayHeight * 0.8) swipe(0.6, 0.4, 100) else SystemClock.sleep(1_500)
        },
    ) {
        val video = result().visibleCenter
        finger.tap(video.x.toDouble() / device.displayWidth, video.y.toDouble() / device.displayHeight) {
            Trace.beginSection(TAP)
            Trace.endSection()
        }
        waitForPlayback()
    }

    private fun scroll(app: String) = measure(app, FrameTimingMetric(), setup = { search() }) { finger.flings() }

    /** `StartupMode.COLD` would drop the shader cache before every start, which daily use does not. */
    private fun coldStart(app: String) = measure(app, StartupTimingMetric(), setup = { dropKernelPageCache() }) {
        startActivityAndWait { it.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK) }
    }

    private fun videoFromLink(app: String) = measure(app, FirstVideoFrame, setup = { clearCache(); startActivityAndWait() }) {
        device.executeShellCommand("am start -a android.intent.action.VIEW -d $VIDEO -p $packageName")
        waitForPlayback()
    }

    private fun measure(
        app: String,
        metric: Metric,
        setup: MacrobenchmarkScope.() -> Unit = {},
        block: MacrobenchmarkScope.() -> Unit,
    ) = rule.measureRepeated(
        packageName = app,
        metrics = listOf(metric),
        // Every other mode uninstalls the app on Android 13, and its data with it.
        compilationMode = CompilationMode.Ignore(),
        iterations = 5,
        setupBlock = {
            killProcess()
            pressHome()
            setup()
        },
        measureBlock = block,
    )
}

private fun MacrobenchmarkScope.clearCache() {
    device.executeShellCommand("am start --activity-clear-task -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$packageName")
    find(By.text(Pattern.compile("(Storage|Speicher).*"))).click()
    val button = By.text(Pattern.compile("Clear cache|Cache leeren"))
    find(button).click()
    find(button.enabled(false))
    pressHome()
}

private fun MacrobenchmarkScope.search() {
    startActivityAndWait()
    if (packageName == FLOW) find(By.desc(Pattern.compile("Search|Suche"))).click()
    val field = find(By.clazz("android.widget.EditText"))
    field.click()
    field.text = "big buck bunny 60fps 4k official blender foundation"
    device.pressEnter()
    find(By.clazz("android.widget.TextView").textStartsWith("Big Buck Bunny"))
    device.waitForIdle()
}

private fun MacrobenchmarkScope.video() {
    device.executeShellCommand("am start -a android.intent.action.VIEW -d $VIDEO -p $packageName")
    waitForPlayback()
    SystemClock.sleep(5_000)
}

/** Waits until the next one can have loaded as well. */
private fun MacrobenchmarkScope.short() {
    device.executeShellCommand("am start -a android.intent.action.VIEW -d $SHORT -p $packageName")
    waitForPlayback()
    SystemClock.sleep(8_000)
}

private fun MacrobenchmarkScope.openComments() {
    find(By.text("Comments")).click()
    find(By.textEndsWith(" replies"))
    SystemClock.sleep(1_000)
}

private fun MacrobenchmarkScope.result() =
    find(By.clazz("android.widget.TextView").textStartsWith("Big Buck Bunny 60fps 4K"))

private fun MacrobenchmarkScope.find(selector: BySelector): UiObject2 =
    checkNotNull(device.wait(Until.findObject(selector), 15_000)) { "$selector is not on the screen" }

/** Both apps show the first frame before the sound starts, and asking for the sound costs them nothing. */
private fun MacrobenchmarkScope.waitForPlayback() {
    val audio = InstrumentationRegistry.getInstrumentation().context.getSystemService(AudioManager::class.java)
    check(device.wait({ audio.activePlaybackConfigurations.isNotEmpty() }, 15_000)) { "No video plays" }
}

private fun MacrobenchmarkScope.swipe(from: Double, to: Double, steps: Int) {
    val x = device.displayWidth * 3 / 4
    device.swipe(x, (device.displayHeight * from).toInt(), x, (device.displayHeight * to).toInt(), steps)
    SystemClock.sleep(1_500)
}

private val FirstVideoFrame = VideoFrame("SELECT MIN(ts) AS ts FROM slice WHERE name IN ('$TAP', 'MetricsLogger:launchObserverNotifyIntentStarted')")

/** The video before shows frames until the next one gets its decoder. */
private val NextVideoFrame = VideoFrame(
    "SELECT MIN(ts) AS ts FROM slice WHERE name = '$TAP'",
    "SELECT MIN(ts) AS ts FROM slice WHERE name LIKE 'createCodec:%' AND ts > (SELECT MIN(ts) FROM slice WHERE name = '$TAP')",
)

private class VideoFrame(private val start: String, private val after: String = start) : TraceMetric() {
    override fun getMeasurements(captureInfo: CaptureInfo, traceSession: TraceProcessor.Session) =
        traceSession.query(
            """
            SELECT (MIN(counter.ts) - start.ts) / 1e6 AS ms
            FROM ($start) start, ($after) after
            JOIN counter ON counter.ts > after.ts AND counter.value > 0
            JOIN process_counter_track track ON track.id = counter.track_id
            JOIN process USING (upid)
            WHERE process.name = '${captureInfo.targetPackageName}'
              AND (track.name LIKE 'SurfaceView[%' OR track.name LIKE 'SurfaceTexture-%')
            HAVING ms IS NOT NULL
            """,
        ).map { Measurement("firstVideoFrameMs", it.double("ms")) }.toList().ifEmpty { error("No video frame in the trace") }
}
