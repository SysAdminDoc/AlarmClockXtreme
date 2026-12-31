package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.theme.TextMuted

/** The way past a place-bound challenge, with what it costs this time. */
@Composable
internal fun PlaceChallengeExitOption(sentences: Int, onExit: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AppTextButton(onClick = onExit) {
            Text(stringResource(R.string.firing_place_exit))
        }
        Text(
            text = pluralStringResource(R.plurals.firing_place_exit_cost, sentences, sentences),
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
