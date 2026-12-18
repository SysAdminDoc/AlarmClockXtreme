package com.sysadmindoc.alarmclock.ui.ringtone

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class RingtonePickerSheetTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun enumerationWarningMentionsYouTubeOnlyWhenAvailable() {
        assertTrue(ringtoneEnumerationWarning(context, youTubeAvailable = true).contains("YouTube"))
        assertFalse(ringtoneEnumerationWarning(context, youTubeAvailable = false).contains("YouTube"))
    }
}
