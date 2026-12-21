package com.sysadmindoc.alarmclock.service

import com.sysadmindoc.alarmclock.data.backup.toAlarmBackup
import com.sysadmindoc.alarmclock.data.backup.toAlarmOrNull
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import java.time.DayOfWeek
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDeleteAfterDismissTest {

    @Test
    fun `one-time alarm with auto-delete enabled deletes immediately when wake confirmation is off`() {
        val alarm = Alarm(id = 1, autoDeleteAfterDismiss = true, wakeConfirmEnabled = false)
        assertTrue(AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm))
        assertTrue(AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(alarm))
    }

    @Test
    fun `one-time alarm with auto-delete off is preserved on dismiss`() {
        val alarm = Alarm(id = 2, autoDeleteAfterDismiss = false)
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm))
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(alarm))
    }

    @Test
    fun `recurring alarms ignore auto-delete flag`() {
        val weekly = Alarm(id = 3, repeatDays = setOf(DayOfWeek.MONDAY), autoDeleteAfterDismiss = true)
        val monthly = Alarm(id = 4, monthlyDay = 15, autoDeleteAfterDismiss = true)

        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterDismiss(weekly))
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterDismiss(monthly))
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(weekly))
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(monthly))
    }

    @Test
    fun `one-time alarm with wake confirmation waits until wake check confirms before deleting`() {
        val alarm = Alarm(id = 5, autoDeleteAfterDismiss = true, wakeConfirmEnabled = true)
        assertFalse(AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm))
        assertTrue(AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(alarm))
    }

    @Test
    fun `autoDeleteAfterDismiss round-trips through backup and new-alarm template`() {
        val alarm = Alarm(id = 6, hour = 7, minute = 15, autoDeleteAfterDismiss = true)
        val restored = alarm.toAlarmBackup().toAlarmOrNull()
        assertNotNull(restored)
        assertTrue(restored!!.autoDeleteAfterDismiss)

        val encodedTemplate = NewAlarmTemplate.encode(alarm)
        val decodedTemplate = NewAlarmTemplate.decode(encodedTemplate)
        assertNotNull(decodedTemplate)
        assertTrue(decodedTemplate!!.autoDeleteAfterDismiss)
    }
}
