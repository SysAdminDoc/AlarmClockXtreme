package com.sysadmindoc.alarmclock.service

import com.sysadmindoc.alarmclock.service.YouTubeAudioDownloader.Companion.MIN_SAFE_VERSION
import com.sysadmindoc.alarmclock.service.YouTubeAudioDownloader.Companion.isBelowMinimumSafe
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeEngineVersionTest {

    @Test
    fun `an engine older than the minimum is flagged`() {
        assertTrue(isBelowMinimumSafe("2025.11.12"))
        assertTrue(isBelowMinimumSafe("2026.06.08"))
        assertTrue("the library's own wording", isBelowMinimumSafe("yt-dlp 2025.11.12"))
        assertTrue("months compare as numbers", isBelowMinimumSafe("2026.5.30"))
    }

    @Test
    fun `the minimum and anything newer is fine`() {
        assertFalse(isBelowMinimumSafe(MIN_SAFE_VERSION))
        assertFalse(isBelowMinimumSafe("2026.12.12"))
        assertFalse(isBelowMinimumSafe("yt-dlp 2026.12.12"))
        assertFalse("a same-day rebuild", isBelowMinimumSafe("2026.06.09.232823"))
    }

    @Test
    fun `an unknown version isn't called old`() {
        assertFalse(isBelowMinimumSafe(""))
        assertFalse(isBelowMinimumSafe("unknown"))
    }
}
