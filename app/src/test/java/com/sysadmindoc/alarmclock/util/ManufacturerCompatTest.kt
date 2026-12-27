package com.sysadmindoc.alarmclock.util

import com.sysadmindoc.alarmclock.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the OEM -> battery-guidance mapping: every aggressive OEM must have
 * actionable steps and a DontKillMyApp link, and unaffected devices must produce
 * no warning. This is the drift guard for the proactive reliability surface.
 */
class ManufacturerCompatTest {

    private val aggressiveOems = listOf(
        "samsung", "xiaomi", "redmi", "poco", "oneplus",
        "huawei", "honor", "oppo", "realme", "vivo", "iqoo",
        "tecno", "infinix", "itel"
    )

    private val deepLinkedOems = listOf(
        "samsung", "xiaomi", "redmi", "poco", "oneplus", "oppo", "realme", "vivo", "iqoo"
    )

    @Test
    fun everyAggressiveOemHasCompleteGuidance() {
        aggressiveOems.forEach { oem ->
            val guidance = ManufacturerCompat.getGuidance(oem)
            assertNotNull("$oem should have guidance", guidance)
            requireNotNull(guidance)
            assertTrue("$oem guidance must have steps", guidance.stepRes.isNotEmpty())
            // A resource id rather than a string: 0 is the "no resource"
            // value, so that is what "set" means here.
            assertTrue("$oem title must be set", guidance.titleRes != 0)
            assertTrue(
                "$oem must link to dontkillmyapp.com",
                guidance.dontKillMyAppUrl.startsWith("https://dontkillmyapp.com/")
            )
        }
    }

    @Test
    fun needsGuidanceMatchesGuidanceAvailability() {
        // The two must never drift: needsBatteryGuidance is derived from getGuidance.
        aggressiveOems.forEach { oem ->
            assertTrue("$oem should need guidance", ManufacturerCompat.needsBatteryGuidance(oem))
        }
    }

    @Test
    fun unaffectedDevicesProduceNoWarning() {
        listOf("google", "motorola", "nothing", "fairphone", "sony", "", "unknownvendor").forEach { oem ->
            assertNull("$oem should have no guidance", ManufacturerCompat.getGuidance(oem))
            assertFalse("$oem should not need guidance", ManufacturerCompat.needsBatteryGuidance(oem))
        }
    }

    @Test
    fun guidanceIsCaseInsensitive() {
        assertNotNull(ManufacturerCompat.getGuidance("Samsung"))
        assertNotNull(ManufacturerCompat.getGuidance("XIAOMI"))
        assertEquals("Samsung", ManufacturerCompat.getGuidance("samsung")?.manufacturer)
    }

    @Test
    fun colorOsVendorUrlMatchesVendor() {
        assertEquals("https://dontkillmyapp.com/oppo", ManufacturerCompat.getGuidance("oppo")?.dontKillMyAppUrl)
        assertEquals("https://dontkillmyapp.com/realme", ManufacturerCompat.getGuidance("realme")?.dontKillMyAppUrl)
    }

    @Test
    fun xiaomiStepsCoverTheLockScreenAndPopUps() {
        listOf("xiaomi", "redmi", "poco").forEach { oem ->
            val steps = requireNotNull(ManufacturerCompat.getGuidance(oem)).stepRes
            assertTrue("$oem lock screen step", R.string.oem_xiaomi_step_lock_screen in steps)
            assertTrue("$oem pop-up step", R.string.oem_xiaomi_step_pop_up in steps)
        }
    }

    @Test
    fun tecnoInfinixAndItelShareOneGuideUnderTheirOwnNames() {
        val names = mapOf(
            "TECNO" to "Tecno",
            "TECNO MOBILE LIMITED" to "Tecno",
            "INFINIX" to "Infinix",
            "INFINIX MOBILITY LIMITED" to "Infinix",
            "itel" to "Itel"
        )
        names.forEach { (reported, shown) ->
            val guidance = requireNotNull(ManufacturerCompat.getGuidance(reported)) { reported }
            assertEquals(shown, guidance.manufacturer)
            assertEquals("https://dontkillmyapp.com/tecno", guidance.dontKillMyAppUrl)
        }
    }

    @Test
    fun supportedAutostartOemsHaveVendorSettingsCandidates() {
        deepLinkedOems.forEach { oem ->
            val guidance = requireNotNull(ManufacturerCompat.getGuidance(oem))
            assertTrue("$oem should have a vendor settings candidate", guidance.settingsIntents.isNotEmpty())
        }
    }

    @Test
    fun samsungCandidateTargetsNeverSleepingApps() {
        val intent = requireNotNull(ManufacturerCompat.getGuidance("samsung"))
            .settingsIntents
            .first()

        assertEquals("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY", intent.action)
        assertEquals("com.samsung.android.lool", intent.packageName)
        assertEquals(2, intent.intExtras["activity_type"])
    }
}
