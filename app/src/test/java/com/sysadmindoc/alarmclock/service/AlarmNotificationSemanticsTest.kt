package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlarmNotificationSemanticsTest {

    @Test
    fun `returns text untouched below Android 17`() {
        val raw = "Alarm ringing"
        assertSame(raw, AlarmNotificationSemantics.styled(raw, AlarmNotificationSemantics.Urgency.DANGER))
        assertSame(raw, AlarmNotificationSemantics.styled(raw, AlarmNotificationSemantics.Urgency.CAUTION))
        assertSame(raw, AlarmNotificationSemantics.styled(raw, AlarmNotificationSemantics.Urgency.SAFE))
    }

    @Test
    fun `maps urgency levels to platform Android 17 semantic style constants`() {
        assertEquals(
            Notification.SEMANTIC_STYLE_SAFE,
            AlarmNotificationSemantics.semanticStyleFor(AlarmNotificationSemantics.Urgency.SAFE)
        )
        assertEquals(
            Notification.SEMANTIC_STYLE_CAUTION,
            AlarmNotificationSemantics.semanticStyleFor(AlarmNotificationSemantics.Urgency.CAUTION)
        )
        assertEquals(
            Notification.SEMANTIC_STYLE_DANGER,
            AlarmNotificationSemantics.semanticStyleFor(AlarmNotificationSemantics.Urgency.DANGER)
        )
    }

    @Test
    fun `empty text returns untouched`() {
        assertEquals("", AlarmNotificationSemantics.styled("", AlarmNotificationSemantics.Urgency.DANGER))
    }
}
