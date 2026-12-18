package com.sysadmindoc.alarmclock.ui.bedtime

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.domain.BreathingPattern
import com.sysadmindoc.alarmclock.domain.ChronotypeEstimator
import com.sysadmindoc.alarmclock.domain.PreSleepTags
import com.sysadmindoc.alarmclock.service.BedtimeZenRuleManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The chronotype quiz, the pre-sleep tags, the breathing patterns, the
 * duration labels and the DND condition text used to be English literals in
 * Kotlin, so a Japanese phone showed them in English.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class BedtimeCopyLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `chronotype questions and answers read in Japanese`() {
        val first = ChronotypeEstimator.questions.first()

        assertEquals(
            "予定のない日、十分に眠ったあと自然に目が覚めるのは何時ごろですか？",
            context.getString(first.prompt)
        )
        assertEquals("6:30より前", context.getString(first.options.first()))
        ChronotypeEstimator.questions.forEach { question ->
            assertJapanese(context.getString(question.prompt))
        }
    }

    @Test
    fun `pre-sleep tags and breathing patterns read in Japanese`() {
        assertEquals(
            listOf("カフェイン", "運動", "アルコール", "ストレス"),
            PreSleepTags.all.map { context.getString(it.labelRes) }
        )
        assertEquals("コーヒー、お茶、エナジードリンク", context.getString(PreSleepTags.all.first().helperRes))
        assertEquals("ボックス", context.getString(BreathingPattern.BOX.displayNameRes))
    }

    @Test
    fun `durations and sleep-cycle options use Japanese units`() {
        assertEquals("8時間0分", formatBedtimeDuration(context, 8, 0))
        assertEquals("22:30（7時間30分）", bedtimeSleepCycleLabel(context, "22:30", 450))
    }

    @Test
    fun `DND condition summary reads in Japanese`() {
        val condition = BedtimeZenRuleManager.buildCondition(context, Uri.parse("bogus://nothing"))

        assertEquals("就寝モードのスケジュールを取得できません", condition.summary)
    }

    private fun assertJapanese(text: String) {
        assertEquals("Expected Japanese text: $text", true, text.any { it.code > 0x2E80 })
    }
}
