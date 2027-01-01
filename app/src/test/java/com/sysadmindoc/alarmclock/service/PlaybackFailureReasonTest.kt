package com.sysadmindoc.alarmclock.service

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaybackFailureReasonTest {

    @Test
    fun `the ring log says what the player tripped over`() {
        fun reason(code: Int) = PlaybackException("boom", null, code).reason()

        assertEquals("IO_FILE_NOT_FOUND", reason(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertEquals("DECODING_FAILED", reason(PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
