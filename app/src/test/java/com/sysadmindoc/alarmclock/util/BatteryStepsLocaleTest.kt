package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The per-manufacturer battery steps in Settings were English strings in
 * ManufacturerCompat, under a Japanese title.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class BatteryStepsLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `Samsung steps read in Japanese`() {
        val steps = ManufacturerCompat.getGuidance("samsung")!!.stepRes.map { context.getString(it) }

        assertEquals("設定 > バッテリー を開く", steps.first())
        assertEquals("AlarmClockXtreme をリストに追加", steps.last())
    }

    @Test
    fun `every manufacturer's steps read in Japanese`() {
        listOf("samsung", "xiaomi", "oneplus", "huawei", "oppo", "vivo", "tecno").forEach { oem ->
            val guidance = ManufacturerCompat.getGuidance(oem)
            assertTrue("$oem has guidance", guidance != null)
            guidance!!.stepRes.forEach { id ->
                val step = context.getString(id)
                assertTrue("$oem step is Japanese: $step", step.any { it.code > 0x2E80 })
            }
        }
    }
}
