package com.sysadmindoc.alarmclock.data.backup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The export warning and the import preview list what a backup carries. Those
 * labels were English in every language.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class BackupLabelsLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `export warning categories read in Japanese`() {
        val warning = BackupManager.assessExportWarning(
            context = context,
            settings = AppSettings(
                webhookUrl = "https://example.com/hook",
                locationName = "Tokyo"
            ),
            alarms = listOf(Alarm(nfcTagId = "04:a1:b2"))
        )

        assertEquals(
            listOf(
                "Webhook の送信先 URL",
                "保存した天気の地点",
                "NFC やバーコードのチャレンジの値"
            ),
            warning.categories
        )
    }

    @Test
    fun `import preview names risky values in Japanese`() {
        val values = BackupManager.riskyImportValues(
            context = context,
            settings = null,
            alarms = listOf(Alarm(guardianPhone = "+15550001111"))
        )

        assertEquals(listOf("アラームのガーディアン連絡先: +15550001111"), values)
    }

    @Test
    fun `Fossify imports land in a group named in Japanese`() {
        val alarm = FossifyImportMapper.toAlarm(
            FossifyAlarmCandidate(
                hour = 6,
                minute = 45,
                label = "",
                repeatDays = emptySet(),
                vibrationEnabled = true,
                sourceWasEnabled = true,
                soundName = "",
                soundUri = ""
            ),
            readableRingtoneUri = "",
            group = context.getString(R.string.backup_fossify_import_group)
        )

        assertEquals("インポート済み", alarm.group)
    }
}
