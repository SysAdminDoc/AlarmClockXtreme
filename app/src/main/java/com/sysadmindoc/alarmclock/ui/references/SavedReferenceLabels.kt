package com.sysadmindoc.alarmclock.ui.references

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.referenceType
import com.sysadmindoc.alarmclock.domain.NfcTagIds

/** The entry's name, or what it holds when it has none. [index] counts entries of its type. */
@Composable
internal fun savedReferenceTitle(entry: SavedReference, index: Int): String = entry.name.ifBlank {
    when (entry.referenceType) {
        SavedReferenceType.PHOTO -> stringResource(R.string.saved_references_photo_number, index + 1)
        else -> savedReferenceValueLabel(entry)
    }
}

/** The same outside a composable. */
internal fun savedReferenceTitle(context: Context, entry: SavedReference, index: Int): String = entry.name.ifBlank {
    when (entry.referenceType) {
        SavedReferenceType.PHOTO -> context.getString(R.string.saved_references_photo_number, index + 1)
        else -> savedReferenceValueLabel(entry)
    }
}

/** What the entry holds, as people read it. A photo has nothing worth showing. */
internal fun savedReferenceValueLabel(entry: SavedReference): String = when (entry.referenceType) {
    SavedReferenceType.NFC -> NfcTagIds.display(entry.value)
    SavedReferenceType.PHOTO -> ""
    else -> entry.value
}
