package com.sysadmindoc.alarmclock.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.TextMuted

/**
 * Reads one NFC tag's id while a small dialog is open. Reader mode keeps the
 * tap inside this app, so a tag holding a link or a contact doesn't open
 * another app instead. [onTagRead] gets the id as the app stores it.
 */
@Composable
fun NfcTagScanButton(
    onTagRead: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.nfc_scan_button)
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val adapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    var scanning by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val latestOnTagRead by rememberUpdatedState(onTagRead)

    OutlinedButton(
        onClick = {
            when {
                adapter == null || activity == null -> problem = R.string.readiness_no_nfc
                !adapter.isEnabled -> problem = R.string.nfc_scan_nfc_off
                else -> {
                    problem = null
                    scanning = true
                }
            }
        },
        shape = AppButtonShape,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Icon(Icons.Default.Nfc, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }

    problem?.let { message ->
        Text(
            text = stringResource(message),
            color = SnoozeYellow,
            style = MaterialTheme.typography.bodySmall
        )
        if (message == R.string.nfc_scan_nfc_off) {
            AppTextButton(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: ActivityNotFoundException) {
                        context.startActivity(
                            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    problem = null
                }
            ) {
                Text(stringResource(R.string.nfc_scan_open_settings))
            }
        }
    }

    if (scanning && adapter != null && activity != null) {
        DisposableEffect(activity, adapter) {
            val main = Handler(Looper.getMainLooper())
            // Called on a binder thread. Two quick reads can both land here
            // before reader mode stops, so only the first one counts.
            val callback = NfcAdapter.ReaderCallback { tag ->
                val id = NfcTagIds.fromBytes(tag.id)
                main.post {
                    if (scanning && id.isNotEmpty()) {
                        scanning = false
                        latestOnTagRead(id)
                    }
                }
            }
            adapter.enableReaderMode(activity, callback, NFC_TAG_READER_FLAGS, null)
            onDispose { adapter.disableReaderMode(activity) }
        }
        AlertDialog(
            onDismissRequest = { scanning = false },
            icon = { Icon(Icons.Default.Nfc, contentDescription = null) },
            title = { Text(stringResource(R.string.nfc_scan_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.nfc_scan_dialog_body), color = TextMuted)
                }
            },
            confirmButton = {},
            dismissButton = {
                AppTextButton(onClick = { scanning = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private const val NFC_TAG_READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or
    NfcAdapter.FLAG_READER_NFC_B or
    NfcAdapter.FLAG_READER_NFC_F or
    NfcAdapter.FLAG_READER_NFC_V or
    NfcAdapter.FLAG_READER_NFC_BARCODE or
    NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
