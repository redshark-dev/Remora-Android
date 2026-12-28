package io.github.redshark_dev.remora.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Another build can be measured beside the installed one: `-e app <id>`. */
val APP = InstrumentationRegistry.getArguments().getString("app") ?: "io.github.redshark_dev.remora"

@RunWith(AndroidJUnit4::class)
class StartupProfile {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(APP, includeInStartupProfile = true) { startActivityAndWait() }
}
