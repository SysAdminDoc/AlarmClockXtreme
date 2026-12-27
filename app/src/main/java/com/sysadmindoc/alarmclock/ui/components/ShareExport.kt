package com.sysadmindoc.alarmclock.ui.components

import android.content.Context
import android.content.Intent
import android.util.Log
import com.sysadmindoc.alarmclock.data.support.SupportExportFile

/** Opens the share sheet for an exported file. False when the phone couldn't. */
internal fun Context.shareExport(export: SupportExportFile, subject: String, chooserTitle: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = export.mimeType
        putExtra(Intent.EXTRA_STREAM, export.uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        startActivity(Intent.createChooser(send, chooserTitle))
        true
    } catch (e: Exception) {
        Log.w("ShareExport", "The share sheet didn't open", e)
        false
    }
}
