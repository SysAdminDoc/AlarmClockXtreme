package com.sysadmindoc.alarmclock.directboot

import android.app.Application
import android.content.Intent
import android.os.UserManager
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The backup alarm screen said "Device is still locked after reboot" on the
 * emulator after the phone had been unlocked. The backup can still go off in
 * the moments after the first unlock, before the regular alarms are back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DirectBootAlarmActivityTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun shownText(unlocked: Boolean): List<String> {
        shadowOf(context.getSystemService(UserManager::class.java)).setUserUnlocked(unlocked)
        val activity = Robolectric.buildActivity(
            DirectBootAlarmActivity::class.java,
            Intent(context, DirectBootAlarmActivity::class.java)
        ).setup().get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
        return (0 until root.childCount).mapNotNull { (root.getChildAt(it) as? TextView)?.text?.toString() }
    }

    @Test
    fun `before the first unlock it says the phone is still locked`() {
        val text = shownText(unlocked = false)

        assertTrue(text.toString(), context.getString(R.string.direct_boot_alarm_message) in text)
    }

    @Test
    fun `after the unlock it no longer says the phone is locked`() {
        val text = shownText(unlocked = true)

        assertTrue(text.toString(), context.getString(R.string.direct_boot_alarm_message_unlocked) in text)
        assertFalse(text.toString(), context.getString(R.string.direct_boot_alarm_message) in text)
    }
}
