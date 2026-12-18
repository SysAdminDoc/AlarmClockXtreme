package com.sysadmindoc.alarmclock.ui.share

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.ringtone.ringtoneEnumerationWarning
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The shared-alarm import screen named its risky fields in English, and the
 * ringtone picker's warnings were English literals.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class ShareAndRingtoneCopyLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `shared import risk chips read in Japanese`() {
        val alarm = Alarm(spotifyUri = "spotify:track:abc", guardianPhone = "+15550001111")

        assertEquals(
            listOf("Spotify の URI", "ガーディアンエンジェルの連絡先"),
            alarm.sharedImportRiskLabelRes().map { context.getString(it) }
        )
        assertEquals(
            "他の人から届いたアラームや公開リンクのアラームにおすすめです。",
            context.getString(R.string.share_import_strip_recommended)
        )
    }

    @Test
    fun `ringtone list warning reads in Japanese`() {
        assertEquals(
            "この端末のサウンドリストを読み込めませんでした。デフォルトとサイレントは引き続き使えます。",
            ringtoneEnumerationWarning(context, youTubeAvailable = false)
        )
        assertEquals(
            true,
            ringtoneEnumerationWarning(context, youTubeAvailable = true).endsWith("YouTube から新しいサウンドを追加することもできます。")
        )
    }
}
