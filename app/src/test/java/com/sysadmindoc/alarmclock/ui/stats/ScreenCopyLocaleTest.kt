package com.sysadmindoc.alarmclock.ui.stats

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Stats, world clock, timer, the YouTube dialog and onboarding each had a few
 * sentences written straight into the composable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class ScreenCopyLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `stats labels read in Japanese`() {
        assertEquals("睡眠が短い日は 12秒 遅い", context.getString(R.string.stats_slower_after_short_sleep, "12秒"))
        assertEquals("5日 連続", context.getString(R.string.stats_streak_badge, "5日"))
        assertEquals("判定: 早め", context.getString(R.string.stats_decision, "早め"))
        assertJapanese(context.getString(R.string.stats_motion_buckets_empty))
    }

    @Test
    fun `timer count uses the Japanese plural`() {
        assertEquals(
            "2 件のタイマーが動作中",
            context.resources.getQuantityString(R.plurals.timer_active_count, 2, 2)
        )
    }

    @Test
    fun `world clock, YouTube and onboarding hints read in Japanese`() {
        assertTrue(context.getString(R.string.worldclock_search_min_chars_hint).startsWith("2 文字以上"))
        assertEquals(
            "yt-dlp 2026.12.01。YouTube の検索やダウンロードが動かなくなったときだけ更新してください。",
            context.getString(R.string.youtube_engine_version_hint, "2026.12.01")
        )
        listOf(
            R.string.youtube_preview_play_failed,
            R.string.youtube_phase_downloading,
            R.string.components_loading_content,
            R.string.onboarding_test_alarm_no_scheduler
        ).forEach { assertJapanese(context.getString(it)) }
    }

    private fun assertJapanese(text: String) {
        assertTrue("Expected Japanese text: $text", text.any { it.code > 0x2E80 })
    }
}
