package com.sysadmindoc.alarmclock.worker

import com.squareup.moshi.JsonDataException
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.remote.ReleaseApi
import com.sysadmindoc.alarmclock.domain.UpdateCheckPolicy
import java.io.IOException
import javax.inject.Inject
import retrofit2.HttpException

/** Reads the latest release's tag, for the daily check and for "Check now" in Settings. */
class UpdateChecker @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val releaseApi: ReleaseApi
) {
    /**
     * The latest release's tag, or null when there was no usable answer:
     * offline, rate limited (60 an hour per IP), no release or no version in
     * its tag. Only an answer counts as the last check Settings shows.
     */
    suspend fun check(nowMillis: Long = System.currentTimeMillis()): String? {
        val tag = try {
            releaseApi.latest().tagName
        } catch (_: IOException) {
            null
        } catch (_: HttpException) {
            null
        } catch (_: JsonDataException) {
            null
        }?.takeIf { UpdateCheckPolicy.parse(it) != null } ?: return null
        preferencesManager.update { it.copy(updateCheckLastMillis = nowMillis, updateCheckLatestTag = tag) }
        return tag
    }
}
