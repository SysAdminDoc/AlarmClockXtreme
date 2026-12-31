package com.sysadmindoc.alarmclock.data.references

import android.annotation.SuppressLint
import android.content.Context
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.NfcTag
import com.sysadmindoc.alarmclock.domain.NfcTagList

/**
 * "Surprise me": each ring asks for one of the saved tags, codes or photos in
 * place of the alarm's own, so no copy by the bed is sure to work. Only the id
 * of the last pick is kept.
 */
object SurpriseTargets {
    const val MIN_TARGETS = 2

    private const val PREFS_NAME = "surprise_targets"

    /** A network is never a surprise: a phone is on the one it's on. */
    val TYPES = setOf(SavedReferenceType.NFC, SavedReferenceType.BARCODE, SavedReferenceType.PHOTO)

    /** The saved entries of [type] to pick from, or none when there are too few for a surprise. */
    fun choices(saved: List<SavedReference>, type: SavedReferenceType): List<SavedReference> =
        if (type !in TYPES) emptyList()
        else SavedReferences.ofType(saved, type).takeIf { it.size >= MIN_TARGETS }.orEmpty()

    /**
     * The target for the ring that first rang at [occurrenceAt], or null for
     * the alarm's own. The same ring keeps its target through snoozes and
     * repeats, and gets null once that target is deleted. A new ring never
     * gets the last ring's. With [remember] off (a test ring) nothing is kept.
     */
    @SuppressLint("ApplySharedPref")
    fun pick(
        context: Context,
        alarmId: Long,
        type: SavedReferenceType,
        saved: List<SavedReference>,
        occurrenceAt: Long,
        remember: Boolean = true
    ): SavedReference? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$alarmId:${type.name}"
        val last = prefs.getString(key, null).orEmpty()
        val lastRing = last.substringBefore(SEPARATOR).toLongOrNull() ?: 0L
        val lastId = last.substringAfter(SEPARATOR, "")
        if (occurrenceAt > 0L && lastRing == occurrenceAt) {
            return SavedReferences.ofType(saved, type).firstOrNull { it.id == lastId }
        }
        val pick = choices(saved, type).filter { it.id != lastId }.randomOrNull() ?: return null
        // commit, so a ring brought back after a kill asks for the same one.
        if (remember) prefs.edit().putString(key, "$occurrenceAt$SEPARATOR${pick.id}").commit()
        return pick
    }

    /** [alarm] asking for [target], called [title], in place of its own tag, code or photo. */
    fun applyTo(alarm: Alarm, target: SavedReference, title: String): Alarm = when (target.referenceType) {
        SavedReferenceType.NFC -> alarm.copy(nfcTagId = NfcTagList.encode(listOf(NfcTag(target.value, title))))
        SavedReferenceType.BARCODE -> alarm.copy(barcodeValue = target.value)
        SavedReferenceType.PHOTO -> alarm.copy(photoMatchUri = target.value)
        else -> alarm
    }

    private const val SEPARATOR = '|'
}
