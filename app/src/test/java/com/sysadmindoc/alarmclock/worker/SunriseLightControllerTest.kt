package com.sysadmindoc.alarmclock.worker

import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #63: the Hue sunrise sent the same 2000 K to every lamp, whatever it could
 * show. Lamps whose bridge answer carries a mirek range now follow the color
 * set in Settings, and lamps without white tuning get brightness only.
 */
class SunriseLightControllerTest {

    @Test
    fun aHueLampWithWhiteTuningReportsItsMiredRangeAndWhatItShows() {
        val json = """
            {"errors":[],"data":[{"id":"3f1a2b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b","type":"light",
            "on":{"on":false},"dimming":{"brightness":42.5,"min_dim_level":0.2},
            "color_temperature":{"mirek":366,"mirek_valid":true,
            "mirek_schema":{"mirek_minimum":153,"mirek_maximum":454}}}]}
        """.trimIndent()

        assertEquals(
            HueLampInfo(mirekRange = 153..454, on = false, brightness = 42.5, mirek = 366),
            SunriseLightController.parseHueLamp(json)
        )
    }

    @Test
    fun aHueLampWithoutWhiteTuningGetsBrightnessOnly() {
        val dimmableOnly = """
            {"errors":[],"data":[{"id":"7b6a5c4d-3e2f-4a10-9b8c-7d6e5f4a3b2c","type":"light",
            "on":{"on":true},"dimming":{"brightness":100.0}}]}
        """.trimIndent()

        assertNull(SunriseLightController.parseHueLamp(dimmableOnly)?.mirekRange)
        assertNull(SunriseLightController.parseHueLamp("""{"errors":[{"description":"not found"}],"data":[]}"""))
        assertNull(SunriseLightController.parseHueLamp("<html>bridge busy</html>"))
        assertNull(
            "a range that starts at zero can't be turned into kelvin",
            SunriseLightController.parseHueLamp(
                """{"data":[{"color_temperature":{"mirek_schema":{"mirek_minimum":0,"mirek_maximum":454}}}]}"""
            )?.mirekRange
        )
    }

    @Test
    fun hueLampsWarmUpAlongTheSameCurveAsDirigeraLamps() {
        val ambiance = 153..454
        // 454 mireds is about 2203 K, the lamp's warmest white.
        assertEquals(454, SunriseLightController.hueMirek(HueSunriseRampPlan.MIN_BRIGHTNESS, ambiance, 4000))
        assertEquals(250, SunriseLightController.hueMirek(HueSunriseRampPlan.MAX_BRIGHTNESS, ambiance, 4000))
        assertEquals(333, SunriseLightController.hueMirek(HueSunriseRampPlan.MAX_BRIGHTNESS, ambiance, 3000))
        // A color lamp starts warmer, at its own 2000 K end.
        assertEquals(500, SunriseLightController.hueMirek(HueSunriseRampPlan.MIN_BRIGHTNESS, 153..500, 4000))
        // A lamp that can't go as cool as asked stops at its coolest.
        assertEquals(250, SunriseLightController.hueMirek(HueSunriseRampPlan.MAX_BRIGHTNESS, 250..454, 6500))
        val mireds = (HueSunriseRampPlan.MIN_BRIGHTNESS..HueSunriseRampPlan.MAX_BRIGHTNESS)
            .map { SunriseLightController.hueMirek(it, ambiance, 5000) }
        assertEquals("mireds only fall as the light cools", mireds.sortedDescending(), mireds)
    }

    @Test
    fun theDefaultHueLookStaysTheWarmWhiteItAlwaysWas() {
        val look = SunriseLook.hue(AppSettings())
        val mireds = (HueSunriseRampPlan.MIN_BRIGHTNESS..HueSunriseRampPlan.MAX_BRIGHTNESS)
            .map { SunriseLightController.hueMirek(it, 153..500, look.endKelvin) }
            .distinct()

        assertEquals(listOf(500), mireds)
        assertEquals(100, look.maxLevel)
        assertEquals(SunriseLook(100, 4000), SunriseLook.dirigera(AppSettings()))
    }

    @Test
    fun hueBrightnessTopsOutAtTheSettingsLevel() {
        assertEquals(100.0, SunriseLightController.huePercent(HueSunriseRampPlan.MAX_BRIGHTNESS, 100), 0.001)
        assertEquals(60.0, SunriseLightController.huePercent(HueSunriseRampPlan.MAX_BRIGHTNESS, 60), 0.001)
        assertEquals(30.0, SunriseLightController.huePercent(127, 60), 0.001)
        assertEquals(1.0, SunriseLightController.huePercent(HueSunriseRampPlan.MIN_BRIGHTNESS, 60), 0.001)
        assertEquals(100.0, SunriseLightController.huePercent(HueSunriseRampPlan.MAX_BRIGHTNESS, 250), 0.001)
    }

    @Test
    fun aTestSunrisePutsHueLampsBackTheWayTheyWere() {
        // A lamp that was off gets its old look back while still on, then goes off.
        assertEquals(
            listOf(
                """{"dimming":{"brightness":80.00},"color_temperature":{"mirek":300}}""",
                """{"on":{"on":false}}"""
            ),
            SunriseLightController.hueRestoreBodies(HueLampInfo(153..454, on = false, brightness = 80.0, mirek = 300))
        )
        assertEquals(
            listOf("""{"on":{"on":false}}"""),
            SunriseLightController.hueRestoreBodies(HueLampInfo(null, on = false, brightness = null, mirek = null))
        )
        assertEquals(
            listOf("""{"on":{"on":true},"dimming":{"brightness":42.50},"color_temperature":{"mirek":366}}"""),
            SunriseLightController.hueRestoreBodies(HueLampInfo(153..454, on = true, brightness = 42.5, mirek = 366))
        )
        assertEquals(
            listOf("""{"on":{"on":true},"dimming":{"brightness":60.00}}"""),
            SunriseLightController.hueRestoreBodies(HueLampInfo(null, on = true, brightness = 60.0, mirek = null))
        )
        assertEquals(
            emptyList<String>(),
            SunriseLightController.hueRestoreBodies(HueLampInfo(null, on = null, brightness = null, mirek = null))
        )
    }
}
