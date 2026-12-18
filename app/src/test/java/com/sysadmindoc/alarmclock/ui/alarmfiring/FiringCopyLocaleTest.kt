package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.RpsChoice
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.challengeColorNameRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The location-dismiss status, the number-sequence prompt, the Rock Paper
 * Scissors buttons, the color names and the grid tile descriptions on the
 * firing screen were English on a Japanese phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class FiringCopyLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `location dismiss status reads in Japanese`() {
        assertEquals(
            "位置を確認しました。保存した場所から 250 m 離れています。アラームを止められます。",
            locationDismissStatusText(context, outsideFence = true, distanceMeters = 250, remainingMeters = 0)
        )
        assertEquals(
            "まだ保存したエリアの中です（40 m）。あと約 60 m 離れるとアラームを止められます。",
            locationDismissStatusText(context, outsideFence = false, distanceMeters = 40, remainingMeters = 60)
        )
    }

    @Test
    fun `challenge labels read in Japanese`() {
        assertEquals(listOf("グー", "パー", "チョキ"), RpsChoice.entries.map { context.getString(it.labelRes) })
        assertEquals(listOf("赤", "緑", "青", "黄"), challengeColorNameRes.map { context.getString(it) })
        assertEquals(
            "小さい数字から順にタップしてください。次は 3 です。",
            context.getString(R.string.challenge_sequence_next_target, 3)
        )
        assertEquals("変化したグリッドのタイル 7", context.getString(R.string.challenge_grid_tile_changed, 7))
    }

    @Test
    fun `Stroop word is a palette index, not English text`() {
        repeat(20) {
            val challenge = ChallengeGenerator.generate(ChallengeType.STROOP) as Challenge.StroopChallenge

            assertTrue(challenge.wordIndex in challengeColorNameRes.indices)
            assertNotEquals(challenge.inkColorIndex, challenge.wordIndex)
        }
    }
}
