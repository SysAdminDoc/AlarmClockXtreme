package com.sysadmindoc.alarmclock.data.template

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class NewAlarmTemplateTest {

    private val workday = Alarm(
        id = 42L,
        hour = 6,
        minute = 15,
        label = "Work",
        isEnabled = false,
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
        ringtoneUri = "content://media/external/audio/media/7",
        vibrationEnabled = false,
        volume = 65,
        gradualVolumeSeconds = 120,
        snoozeDurationMinutes = 7,
        maxSnoozeCount = 2,
        challengeType = "NFC_SCAN",
        nfcTagId = "04a1\tKitchen\n04b2",
        challengeChain = "NFC_SCAN,MATH_HARD",
        challengeRepeatCount = 2,
        snoozeEnabled = false,
        createdAt = 1_700_000_000_000L,
        nextTriggerTime = 1_700_000_500_000L,
        sortOrder = 3_000,
        specificDate = "2026-12-24"
    )

    @Test
    fun `a template keeps the alarm setup and drops what makes it one alarm`() {
        val template = requireNotNull(NewAlarmTemplate.decode(NewAlarmTemplate.encode(workday)))

        assertEquals("Work", template.label)
        assertEquals(workday.repeatDays, template.repeatDays)
        assertEquals(workday.ringtoneUri, template.ringtoneUri)
        assertFalse(template.vibrationEnabled)
        assertEquals(65, template.volume)
        assertEquals(120, template.gradualVolumeSeconds)
        assertEquals(7, template.snoozeDurationMinutes)
        assertEquals(2, template.maxSnoozeCount)
        assertFalse(template.snoozeEnabled)
        assertEquals("NFC_SCAN", template.challengeType)
        assertEquals("04a1\tKitchen\n04b2", template.nfcTagId)
        assertEquals("NFC_SCAN,MATH_HARD", template.challengeChain)
        assertEquals(2, template.challengeRepeatCount)

        assertEquals(0L, template.id)
        assertTrue(template.isEnabled)
        assertEquals(0L, template.nextTriggerTime)
        assertEquals(0, template.sortOrder)
        assertEquals("", template.specificDate)
        assertFalse(
            "the source alarm's creation time must not travel",
            template.createdAt == workday.createdAt
        )
    }

    @Test
    fun `a new alarm from the template takes the time it is given`() {
        val template = requireNotNull(NewAlarmTemplate.decode(NewAlarmTemplate.encode(workday)))

        val fresh = NewAlarmTemplate.newAlarm(template, hour = 21, minute = 40)

        assertEquals(21, fresh.hour)
        assertEquals(40, fresh.minute)
        assertEquals(0L, fresh.id)
        assertTrue(fresh.isEnabled)
        assertEquals(workday.repeatDays, fresh.repeatDays)
    }

    @Test
    fun `nothing saved or a damaged value gives no template`() {
        assertNull(NewAlarmTemplate.decode(""))
        assertNull(NewAlarmTemplate.decode("   "))
        assertNull(NewAlarmTemplate.decode("{not json"))
        assertNull(NewAlarmTemplate.decode("{\"version\":99,\"alarm\":{}}"))
    }
}
