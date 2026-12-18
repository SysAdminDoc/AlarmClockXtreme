package com.sysadmindoc.alarmclock.worker

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianEscalationPolicyTest {
    @Test
    fun withPermissionAPhoneSendsTheTextItself() {
        assertTrue(GuardianEscalationPolicy.canSendDirectSms(canText = true, hasSendSmsPermission = true))
    }

    @Test
    fun aDeviceThatCantTextNeverSendsDirectly() {
        assertFalse(GuardianEscalationPolicy.canSendDirectSms(canText = false, hasSendSmsPermission = true))
    }

    @Test
    fun missingPermissionUsesComposerPath() {
        assertFalse(GuardianEscalationPolicy.canSendDirectSms(canText = true, hasSendSmsPermission = false))
    }

    @Test
    fun readinessMarksMissingSmsAsActionableInEveryBuild() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = true,
            enabledAlarmCount = 2,
            hasSendSmsPermission = false,
            hasCallPhonePermission = false
        )

        assertEquals(2, readiness.enabledAlarmCount)
        assertEquals(GuardianSmsPath.NEEDS_SEND_SMS_PERMISSION, readiness.smsPath)
        assertTrue(readiness.needsSmsPermission)
        assertTrue(readiness.needsCallPermission)
        assertTrue(readiness.needsUserAction)
        assertFalse(readiness.hasCallPhonePermission)
    }

    @Test
    fun readinessWithTheGrantSendsDirectly() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = true,
            enabledAlarmCount = 1,
            hasSendSmsPermission = true,
            hasCallPhonePermission = true
        )

        assertEquals(GuardianSmsPath.DIRECT_SMS, readiness.smsPath)
        assertFalse(readiness.needsUserAction)
    }

    @Test
    fun readinessOnADeviceThatCantTextIsComposerOnly() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = false,
            enabledAlarmCount = 1,
            hasSendSmsPermission = false,
            hasCallPhonePermission = true
        )

        assertEquals(GuardianSmsPath.SMS_COMPOSER, readiness.smsPath)
        assertFalse(readiness.needsSmsPermission)
        assertFalse(readiness.needsCallPermission)
        assertFalse(readiness.needsUserAction)
        assertTrue(readiness.hasCallPhonePermission)
    }

    @Test
    fun readinessIsInactiveWithoutGuardianAlarms() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = true,
            enabledAlarmCount = 0,
            hasSendSmsPermission = true,
            hasCallPhonePermission = true
        )

        assertEquals(GuardianSmsPath.INACTIVE, readiness.smsPath)
        assertFalse(readiness.hasEnabledAlarms)
        assertFalse(readiness.needsCallPermission)
        assertFalse(readiness.needsUserAction)
    }

    @Test
    fun withoutGrantsItAsksForTextsThenCalls() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = true,
            enabledAlarmCount = 1,
            hasSendSmsPermission = false,
            hasCallPhonePermission = false
        )

        assertEquals(
            listOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE),
            readiness.missingPermissions
        )
    }

    @Test
    fun aDeviceThatCantTextNeverAsksForTexts() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = false,
            enabledAlarmCount = 1,
            hasSendSmsPermission = false,
            hasCallPhonePermission = false
        )

        assertEquals(listOf(Manifest.permission.CALL_PHONE), readiness.missingPermissions)
    }

    @Test
    fun nothingToAskForOnceBothAreGranted() {
        val readiness = GuardianEscalationPolicy.readiness(
            canText = true,
            enabledAlarmCount = 1,
            hasSendSmsPermission = true,
            hasCallPhonePermission = true
        )

        assertTrue(readiness.missingPermissions.isEmpty())
    }

    @Test
    fun sanitisePhoneStripsUssdControlChars() {
        assertEquals(
            "+1555-123",
            GuardianEscalationPolicy.sanitisePhone("+1 (555) abc-*123#")
        )
    }

    @Test
    fun sanitisePhoneRejectsUnusableInput() {
        assertNull(GuardianEscalationPolicy.sanitisePhone("call me"))
        assertNull(GuardianEscalationPolicy.sanitisePhone("12"))
    }

    @Test
    fun buildMessageIncludesLabel() {
        val message = GuardianEscalationPolicy.buildMessage("Work alarm")

        assertTrue(message.contains("Work alarm"))
        assertTrue(message.contains("was not dismissed"))
    }

    @Test
    fun anUnlabelledAlarmIsCalledByTheFallbackName() {
        assertEquals("Alarm", GuardianEscalationPolicy.alarmName("", "Alarm"))
        assertEquals("Alarm", GuardianEscalationPolicy.alarmName("   ", "Alarm"))
        assertEquals("Alarm", GuardianEscalationPolicy.alarmName(null, "Alarm"))
        assertEquals("Work", GuardianEscalationPolicy.alarmName(" Work ", "Alarm"))
    }
}
