package com.sysadmindoc.alarmclock.data.template

import com.squareup.moshi.JsonDataException
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import java.io.IOException

/**
 * The setup a new alarm starts from, saved with "Save as default for new
 * alarms" in the editor. It's kept in settings as the share payload's JSON,
 * so it carries every alarm field and reads back the way a shared alarm does.
 *
 * A template is a setup, not an alarm. It never carries an id, an on or off
 * state, a next ring time, a one-off date, a place in the list or a creation
 * time, whichever alarm it was saved from.
 */
object NewAlarmTemplate {

    fun fromAlarm(alarm: Alarm): Alarm = alarm.copy(
        id = 0,
        isEnabled = true,
        nextTriggerTime = 0,
        sortOrder = 0,
        specificDate = "",
        createdAt = 0
    )

    fun encode(alarm: Alarm): String = AlarmShareCodec.encodeJson(fromAlarm(alarm))

    /** The saved template, or null when there is none or it can't be read. */
    fun decode(json: String): Alarm? {
        if (json.isBlank()) return null
        return try {
            fromAlarm(AlarmShareCodec.decodeJson(json))
        } catch (_: IOException) {
            null
        } catch (_: JsonDataException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** A new, unsaved alarm set up like [template], ringing at the given time. */
    fun newAlarm(template: Alarm, hour: Int, minute: Int): Alarm =
        fromAlarm(template).copy(hour = hour, minute = minute)
}
