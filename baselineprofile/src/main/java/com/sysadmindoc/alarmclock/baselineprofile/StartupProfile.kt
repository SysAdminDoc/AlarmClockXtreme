package com.sysadmindoc.alarmclock.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val PACKAGE = "com.sysadmindoc.alarmclock"

/** Libraries with a profile inside them already. The build adds those by itself. */
private val BRING_THEIR_OWN =
    listOf("Landroidx/compose/", "Landroidx/datastore/", "Landroidx/lifecycle/", "Landroidx/activity/")

/** Opens the app, then each tab and the editor: what someone setting an alarm at night waits for. */
@RunWith(AndroidJUnit4::class)
class RecordBaselineProfile {
    @get:Rule
    val profile = BaselineProfileRule()

    @Test
    fun startAndLookAround() = profile.collect(
        packageName = PACKAGE,
        includeInStartupProfile = false,
        filterPredicate = { rule -> BRING_THEIR_OWN.none { it in rule } }
    ) {
        startToAlarms()
        for (tab in listOf("Timer", "Today", "Settings", "Alarms")) {
            device.findObject(By.text(tab))?.click()
            device.waitForIdle()
        }
        device.findObject(By.text("New alarm"))?.click()
        device.wait(Until.hasObject(By.text("Save")), 5_000)
        device.pressBack()
        device.waitForIdle()
    }
}

/** Cold start with the profile and without it. */
@RunWith(AndroidJUnit4::class)
class MeasureStartup {
    @get:Rule
    val benchmark = MacrobenchmarkRule()

    @Test
    fun withoutProfile() = coldStart(CompilationMode.None())

    @Test
    fun withProfile() = coldStart(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun coldStart(mode: CompilationMode) = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = 10,
        startupMode = StartupMode.COLD,
        compilationMode = mode,
        setupBlock = {
            startToAlarms()
            pressHome()
        }
    ) {
        startActivityAndWait()
    }
}

/** The first start opens on the welcome pages; every one after it opens on the alarms. */
private fun MacrobenchmarkScope.startToAlarms() {
    pressHome()
    startActivityAndWait()
    repeat(12) {
        if (device.wait(Until.hasObject(By.text("Alarms")), 1_500)) return
        val next = listOf("Set up later", "Skip", "Get started", "Next", "Continue", "Finish", "Done", "Not now")
            .firstNotNullOfOrNull { device.findObject(By.text(it)) }
        next?.click() ?: device.pressBack()
        device.waitForIdle()
    }
}
