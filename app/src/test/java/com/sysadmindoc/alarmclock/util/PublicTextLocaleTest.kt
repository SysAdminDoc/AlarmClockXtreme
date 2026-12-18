package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lock-screen and notification text (the wake-up check, the Quick Settings
 * subtitle, the guardian text and the calendar alarm's label) was English in
 * every language.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class PublicTextLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `wake check title and text read in Japanese`() {
        assertEquals("起きていますか？", AlarmPublicText.wakeConfirmTitle(context, "ジム", hideLabel = true))
        assertEquals("起床確認: ジム", AlarmPublicText.wakeConfirmTitle(context, "ジム", hideLabel = false))
        assertEquals(
            "60 秒以内に確認しないと、アラームがもう一度鳴ります（残り 2 回）。",
            AlarmPublicText.wakeConfirmText(context, waitSeconds = 60, remainingAttempts = 2)
        )
        assertEquals(
            "最終確認です。60 秒以内に確認してください。",
            AlarmPublicText.wakeConfirmText(context, waitSeconds = 60, remainingAttempts = 0)
        )
    }

    @Test
    fun `hidden labels fall back to Japanese copy`() {
        assertEquals("アラーム", AlarmPublicText.requiredAlarmLabel(context, "通院", hideLabel = true))
        assertEquals("次のアラーム", AlarmPublicText.quickSettingsSubtitle(context, "通院", hideLabel = true))
    }

    @Test
    fun `guardian text and calendar alarm label read in Japanese`() {
        val message = GuardianEscalationPolicy.buildMessage(context, "仕事")

        assertTrue(message, message.contains("仕事"))
        assertTrue(message, message.contains("解除されませんでした"))
        assertEquals("予定の前: 会議", context.getString(R.string.calendar_auto_alarm_label, "会議"))
    }
}
