package com.sysadmindoc.alarmclock.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter.SplitTime

/** Clock digits with a smaller AM/PM on the side the language puts it: after in English, before in Japanese. */
@Composable
internal fun SplitClock(
    time: SplitTime,
    gap: Dp,
    meridiemBottom: Dp,
    modifier: Modifier = Modifier,
    meridiem: @Composable (Modifier) -> Unit,
    digits: @Composable () -> Unit
) {
    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        if (time.meridiem.isNotBlank() && time.meridiemFirst) {
            meridiem(Modifier.padding(end = gap, bottom = meridiemBottom))
        }
        digits()
        if (time.meridiem.isNotBlank() && !time.meridiemFirst) {
            meridiem(Modifier.padding(start = gap, bottom = meridiemBottom))
        }
    }
}
