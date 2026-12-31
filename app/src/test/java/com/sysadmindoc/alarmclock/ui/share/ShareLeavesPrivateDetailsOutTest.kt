package com.sysadmindoc.alarmclock.ui.share

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A shared link held the sender's Guardian number, home coordinates, Wi-Fi
 * name, codes and webhook. Only the person receiving it was asked about them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class ShareLeavesPrivateDetailsOutTest {

    @get:Rule
    val compose = createComposeRule()

    private val alarm = Alarm(
        id = 4L,
        hour = 6,
        minute = 45,
        label = "Gym",
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
        ringtoneUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2FJane%2Fwake.mp3",
        challengeType = "NFC_SCAN",
        challengeChain = "MATH_EASY,NFC_SCAN",
        nfcTagId = "04a1b2",
        barcodeValue = "5012345678900",
        photoMatchUri = "content://media/external/images/media/12",
        guardianEnabled = true,
        guardianPhone = "+15555550100",
        // Switched off, but the place is still stored.
        locationDismissEnabled = false,
        locationDismissLat = 27.0998,
        locationDismissLng = -82.4543,
        skipPlaceLat = 41.3851,
        skipPlaceLng = 2.1734,
        wifiDismissSsid = "Home network",
        internetRadioUrl = "https://radio.example.net/stream",
        morningRoutine = "Take the pills",
        dismissActionType = "WEBHOOK",
        dismissActionPayload = "https://hooks.example.net/abc"
    )

    private var shared: Alarm? = null

    private fun open() = compose.setContent {
        AlarmClockXtremeTheme { ShareAlarmDialog(alarm = alarm, onShare = { shared = it }, onDismiss = {}) }
    }

    private fun link(): String = AlarmShareCodec.createDeepLink(requireNotNull(shared))

    private fun received(): Alarm =
        AlarmShareCodec.decodeToken(link().substringAfter("${AlarmShareCodec.DATA_PARAM}=")).getOrThrow()

    @Test
    fun `a link holds none of them`() {
        open()
        compose.onNodeWithText("Include private details").assertIsOff()

        compose.onNodeWithText("Share").performClick()

        val received = received()
        assertEquals(emptyList<Int>(), received.sharedImportRiskLabelRes())
        assertEquals("NONE", received.dismissActionType)
        assertEquals("", received.dismissActionPayload)
        assertEquals(0.0, received.locationDismissLat, 0.0)
        assertEquals(0.0, received.skipPlaceLat, 0.0)
        assertEquals("NONE", received.challengeType)
        assertEquals("MATH_EASY", received.challengeChain)
        // What makes it this alarm goes along.
        assertEquals("Gym", received.label)
        assertEquals(6 to 45, received.hour to received.minute)
        assertEquals(alarm.repeatDays, received.repeatDays)

        val text = AlarmShareCodec.encodeJson(requireNotNull(shared))
        listOf(
            "5555550100", "27.09", "82.45", "41.38", "2.17", "Home network", "04a1b2", "5012345678900",
            "Jane", "hooks.example", "radio.example", "pills"
        ).forEach { assertFalse("the link holds $it", text.contains(it)) }
    }

    @Test
    fun `switched on, they go along`() {
        open()

        compose.onNodeWithText("Include private details").performClick()
        compose.onNodeWithText("Share").performClick()

        val received = received()
        assertEquals("+15555550100", received.guardianPhone)
        assertEquals("Home network", received.wifiDismissSsid)
        assertEquals("https://hooks.example.net/abc", received.dismissActionPayload)
        assertEquals("NFC_SCAN", received.challengeType)
    }

    @Test
    fun `the sender sees what stays behind`() {
        open()

        compose.onNodeWithText("Guardian Angel contact", substring = true).assertIsDisplayed()
        assertEquals(
            setOf(
                R.string.share_risk_custom_sound, R.string.share_risk_radio, R.string.share_risk_guardian,
                R.string.share_risk_nfc, R.string.share_risk_barcode, R.string.share_risk_photo,
                R.string.share_risk_wifi, R.string.share_risk_location, R.string.share_risk_skip_place,
                R.string.share_risk_morning_routine,
                R.string.share_risk_dismiss_action
            ),
            alarm.privateDetailLabelRes().toSet()
        )
    }

    @Test
    fun `an alarm with nothing private in it needs no question`() {
        val plain = Alarm(hour = 7, minute = 0, ringtoneUri = "content://settings/system/alarm_alert")

        assertEquals(emptyList<Int>(), plain.privateDetailLabelRes())
        assertEquals(plain.sanitized(), AlarmShareCodec.withoutPrivateDetails(plain))
    }

    @Test
    fun `the receiving side is told about a saved place and a webhook too`() {
        val listed = alarm.sharedImportRiskLabelRes()

        assertTrue(R.string.share_risk_location in listed)
        assertTrue(R.string.share_risk_dismiss_action in listed)
    }
}
